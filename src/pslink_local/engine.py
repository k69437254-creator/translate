from __future__ import annotations

import json
import os
import shutil
import subprocess
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any


class EngineError(RuntimeError):
    pass


class LocalLlamaServer:
    """Local llama.cpp runtime bound only to loopback; no remote provider or API key."""

    def __init__(
        self,
        model_path: str | Path,
        runtime_path: str | Path = "llama-server",
        host: str = "127.0.0.1",
        port: int = 18991,
        context_size: int = 8192,
        parallel_slots: int = 1,
        model_key: str = "quality",
        log_path: str | Path = ".pslink-work/llama-server.log",
    ):
        self.model_path = Path(model_path)
        self.runtime_path = str(runtime_path)
        self.host = host
        self.port = int(port)
        self.context_size = int(context_size)
        self.parallel_slots = int(parallel_slots)
        self.model_key = model_key
        self.log_path = Path(log_path)
        self.process: subprocess.Popen[bytes] | None = None
        self._log_handle = None

    def _gpu_count(self) -> int:
        if not shutil.which("nvidia-smi"):
            return 0
        try:
            result = subprocess.run(
                ["nvidia-smi", "-L"], capture_output=True, text=True, timeout=10, check=False
            )
            return sum(1 for line in result.stdout.splitlines() if line.startswith("GPU "))
        except (OSError, subprocess.TimeoutExpired):
            return 0

    def build_command(self) -> list[str]:
        executable = shutil.which(self.runtime_path) or self.runtime_path
        command = [
            executable,
            "--model", str(self.model_path),
            "--host", self.host,
            "--port", str(self.port),
            "--ctx-size", str(self.context_size),
            "--parallel", str(self.parallel_slots),
            "--n-gpu-layers", "99",
            "--jinja",
        ]
        gpu_count = self._gpu_count()
        if gpu_count >= 2:
            command.extend(["--split-mode", "layer", "--tensor-split", ",".join(["1"] * gpu_count)])
        return command

    def start(self, timeout_seconds: int = 180) -> None:
        if not self.model_path.exists():
            raise EngineError(f"Model file not found: {self.model_path}. Run `pslink-local models download` first.")
        executable = shutil.which(self.runtime_path)
        if not executable and not Path(self.runtime_path).exists():
            raise EngineError(
                "llama-server was not found. Build the local runtime with scripts/build_llama_cpp.sh "
                "or set --runtime to its executable path."
            )
        self.log_path.parent.mkdir(parents=True, exist_ok=True)
        self._log_handle = self.log_path.open("ab")
        command = self.build_command()
        self.process = subprocess.Popen(
            command,
            stdin=subprocess.DEVNULL,
            stdout=self._log_handle,
            stderr=subprocess.STDOUT,
        )
        deadline = time.monotonic() + timeout_seconds
        last_error = "not ready"
        while time.monotonic() < deadline:
            if self.process.poll() is not None:
                raise EngineError(f"llama-server exited with code {self.process.returncode}. Log: {self.log_path}")
            try:
                request = urllib.request.Request(f"http://{self.host}:{self.port}/health", method="GET")
                with urllib.request.urlopen(request, timeout=2) as response:
                    if response.status == 200:
                        return
            except (urllib.error.URLError, TimeoutError, OSError) as exc:
                last_error = str(exc)
            time.sleep(2)
        self.stop()
        raise EngineError(f"llama-server did not become ready in {timeout_seconds}s: {last_error}. Log: {self.log_path}")

    def translate_prompt(self, prompt: str, max_tokens: int = 1024, temperature: float = 0.0) -> str:
        payload: dict[str, Any] = {
            "model": "local-qwen-dialogue",
            "messages": [{"role": "user", "content": prompt}],
            "temperature": temperature,
            "top_p": 0.95 if self.model_key == "quality" else 0.9,
            "top_k": -1 if self.model_key == "quality" else 40,
            "repeat_penalty": 1.0 if self.model_key == "quality" else 1.05,
            "max_tokens": max_tokens,
            "stream": False,
        }
        encoded = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        request = urllib.request.Request(
            f"http://{self.host}:{self.port}/v1/chat/completions",
            data=encoded,
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(request, timeout=900) as response:
                result = json.loads(response.read().decode("utf-8"))
            return result["choices"][0]["message"]["content"]
        except (urllib.error.URLError, TimeoutError, OSError, KeyError, IndexError, json.JSONDecodeError) as exc:
            raise EngineError(f"Local inference request failed: {exc}") from exc

    def stop(self) -> None:
        if self.process and self.process.poll() is None:
            self.process.terminate()
            try:
                self.process.wait(timeout=15)
            except subprocess.TimeoutExpired:
                self.process.kill()
                self.process.wait(timeout=5)
        if self._log_handle:
            self._log_handle.close()
            self._log_handle = None

    def __enter__(self) -> "LocalLlamaServer":
        self.start()
        return self

    def __exit__(self, exc_type, exc, tb) -> None:
        self.stop()
