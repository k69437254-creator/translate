#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

pkg update -y
pkg install -y python python-pip git unzip zip
python -m pip install -e .

cat <<'MSG'
PS-Link Local Translator is installed as a Python project.
Termux is suitable for inspecting files and preparing/pushing this repository.
For fast translation of hundreds of thousands of records, run the same project
on a CUDA GPU host (for example a Kaggle GPU session). The model is local and
needs no external API key, but Android CPU-only inference will be much slower.
MSG
