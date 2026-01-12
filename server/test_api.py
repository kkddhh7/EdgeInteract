"""
Quick manual API test script for the Django server.
# Update HOST, token, and image path before running.
"""
import os
import tempfile
from pathlib import Path

import requests  # pip install requests

SERVER_URL = os.getenv("SERVER_URL", "https://0501kdh7.pythonanywhere.com").rstrip("/")
# Use the DRF token generated via `python manage.py drf_create_token <username>`
SERVER_TOKEN = os.getenv("SERVER_TOKEN", "").strip()
EDGE_ID = os.getenv("EDGE_ID", "edge-1")


def _get_image_path():
    env_path = os.getenv("IMAGE_PATH", "").strip()
    if env_path:
        return Path(env_path)
    try:
        from PIL import Image  # Pillow in requirements.txt
    except Exception:
        return None
    out = Path(tempfile.gettempdir()) / "photoblog_test_upload.jpg"
    img = Image.new("RGB", (640, 360), (12, 12, 18))
    img.save(out, format="JPEG", quality=85)
    return out


def main():
    if not SERVER_TOKEN:
        raise SystemExit("SERVER_TOKEN env var is required (DRF Token auth).")
    headers = {"Authorization": f"Token {SERVER_TOKEN}", "Accept": "application/json"}

    image_path = _get_image_path()
    if not image_path or not image_path.exists():
        raise SystemExit("No IMAGE_PATH provided and failed to generate a temp image.")

    # Create Post
    data = {
        "title": "Unknown Person",
        "text": "uploaded by script",
        "label": "unknown",
        "edge_id": EDGE_ID,
    }
    with open(image_path, "rb") as f:
        file = {"image": f}
        res = requests.post(f"{SERVER_URL}/api_root/Post/", data=data, files=file, headers=headers)
    print("POST /api_root/Post/ ->", res.status_code, res.text)

    # Queue a TTS command
    post_id = res.json().get("id")
    cmd = {
        "edge_id": EDGE_ID,
        "post": post_id,
        "action": "play_tts",
        "text": "방문자입니다. 잠시만 기다려 주세요.",
        "volume": 80,
    }
    res = requests.post(f"{SERVER_URL}/api_root/command/", json=cmd, headers=headers)
    print("POST /api_root/command/ ->", res.status_code, res.text)


if __name__ == "__main__":
    main()
