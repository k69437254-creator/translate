#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

command -v keytool >/dev/null || {
  echo "Install a JDK in Termux first, for example: pkg install openjdk-17"
  exit 1
}
command -v base64 >/dev/null || { echo "base64 command is required"; exit 1; }

home_dir="$HOME/.pslink-signing"
mkdir -p "$home_dir"
chmod 700 "$home_dir"
keystore="$home_dir/lumen-lingua-upload.jks"
b64file="$home_dir/lumen-lingua-upload.b64"
if [[ -e "$keystore" ]]; then
  echo "Refusing to overwrite an existing keystore: $keystore"
  exit 1
fi

echo "Create one long-term signing key for future PS-Link/Lumen Lingua updates."
echo "Keep the keystore and passwords private; never upload them to GitHub as files."
keytool -genkeypair -v \
  -keystore "$keystore" \
  -alias lumen-lingua \
  -keyalg RSA -keysize 3072 -validity 10000 \
  -storetype JKS
chmod 600 "$keystore"
base64 < "$keystore" | tr -d '\n' > "$b64file"
chmod 600 "$b64file"
echo
echo "Keystore created: $keystore"
echo "Base64 secret file: $b64file"
echo "Add these GitHub Actions repository secrets manually:"
echo "  PSLINK_KEYSTORE_BASE64  <- contents of $b64file"
echo "  PSLINK_KEYSTORE_PASSWORD <- the store password you entered"
echo "  PSLINK_KEY_ALIAS         <- lumen-lingua"
echo "  PSLINK_KEY_PASSWORD      <- the key password you entered"
echo "Never paste the keystore, base64 content or passwords into a chat or commit them."
