import os
from datetime import datetime
from pathlib import Path

import cv2
import requests


class ChangeDetection:
    """
    Simple change detector that saves new person detections locally and posts them to the Django server.
    Environment variables:
        EDGE_SERVER (default: http://127.0.0.1:8000)
        EDGE_TOKEN  (DRF Token)
        EDGE_ID     (identifier for this edge device, used by command queue)
        EDGE_DISABLE_POST (set to 1 to skip network calls)
    """

    HOST = os.getenv("EDGE_SERVER", "http://127.0.0.1:8000")
    TOKEN = os.getenv("EDGE_TOKEN", "68d26cb06370794e1163e95217a29714e4eaa0aa")
    EDGE_ID = os.getenv("EDGE_ID", "edge-1")

    def __init__(self, names):
        self.result_prev = [0 for _ in range(len(names))]
        self.token = self.TOKEN
        self.enabled = os.getenv("EDGE_DISABLE_POST") not in ("1", "true", "True")
        print(f"ChangeDetection: network posting {'enabled' if self.enabled else 'disabled'} (EDGE_ID={self.EDGE_ID})")

    def add(self, names, detected_current, save_dir, image):
        title = ""
        text = ""
        change_flag = 0

        for i in range(len(self.result_prev)):
            if self.result_prev[i] == 0 and detected_current[i] == 1:
                change_flag = 1
                title = names[i]
                text += names[i] + ", "

        self.result_prev = detected_current[:]

        if change_flag == 1:
            self.send(title, text, save_dir, image)

    def send(self, title, text, save_dir, image):
        now = datetime.now()

        # Save locally for audit/debug
        save_dir_path = Path(save_dir)
        save_path = Path(os.getcwd()) / save_dir_path / "detected" / str(now.year) / str(now.month) / str(now.day)
        save_path.mkdir(parents=True, exist_ok=True)

        full_path = save_path / f"{now.hour}-{now.minute}-{now.second}-{now.microsecond}.jpg"

        dst = cv2.resize(image, dsize=(320, 240), interpolation=cv2.INTER_AREA)
        cv2.imwrite(str(full_path), dst)

        if not self.enabled:
            print(f"ChangeDetection: saved locally to {full_path} (network disabled)")
            return

        headers = {
            "Authorization": "Token " + self.token,
            "Accept": "application/json",
        }

        data = {
            "title": title or "Unknown Person",
            "text": text or "person detected",
            "label": "unknown",
            "edge_id": self.EDGE_ID,
            "created_date": now.isoformat(),
            "published_date": now.isoformat(),
        }

        try:
            with open(full_path, "rb") as f:
                files = {"image": f}
                res = requests.post(self.HOST + "/api_root/Post/", data=data, files=files, headers=headers, timeout=10)
                print("ChangeDetection: POST", res.status_code, res.text)
        except Exception as e:
            print(f"ChangeDetection: failed to POST to {self.HOST}: {e}")
