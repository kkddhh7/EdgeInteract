#!/usr/bin/env python3
"""
YOLOv5 웹캠 감지 + 얼굴 매칭 + 서버 업로드 + 명령 폴링
 - 사람 감지 후 얼굴 임베딩 매칭(owner/friend)
 - owner면 로컬 환영 TTS 후 업로드 생략
 - friend면 서버에 label=friend, person_name 포함 업로드
 - unknown이면 label=unknown 업로드 + 임베딩 캐시
 - 서버 명령(pending) 폴링: intruder_alert, play_tts, register_friend
"""

import json
import os
import re
import shutil
import subprocess
import sys
import threading
import time
from pathlib import Path

import cv2
import numpy as np
import requests
import torch

# YOLOv5 임포트
FILE = Path(__file__).resolve()
ROOT = FILE.parents[0]
if str(ROOT) not in sys.path:
    sys.path.append(str(ROOT))

from models.common import DetectMultiBackend
from utils.dataloaders import LoadStreams
from utils.general import non_max_suppression, scale_boxes


def _load_env_file(path: Path):
    """
    Minimal .env loader (no external dependency).
    - Ignores blank lines and comments
    - Supports: KEY=VALUE, export KEY=VALUE
    - Does not override already-set environment variables
    """
    try:
        if not path.exists():
            return
        for raw in path.read_text(encoding="utf-8").splitlines():
            line = raw.strip()
            if not line or line.startswith("#"):
                continue
            if line.startswith("export "):
                line = line[len("export ") :].strip()
            if "=" not in line:
                continue
            key, value = line.split("=", 1)
            key = key.strip()
            value = value.strip().strip('"').strip("'")
            if key and key not in os.environ:
                os.environ[key] = value
    except Exception:
        # best-effort; env loading should never crash edge runtime
        return


def _env_first(*keys: str, default: str = "") -> str:
    for key in keys:
        value = os.getenv(key)
        if value is None:
            continue
        value = str(value).strip()
        if value:
            return value
    return default


# Optional: load secrets/config from edge/.env (ignored by git)
_load_env_file(Path(os.getenv("EDGE_ENV_PATH", str(ROOT / ".env"))))

# 서버/동작 설정
SERVER_URL = _env_first("SERVER_URL", "EDGE_SERVER", default="http://127.0.0.1:8000")
SERVER_TOKEN = _env_first("SERVER_TOKEN", "EDGE_TOKEN", "EDGE_SERVER_TOKEN", default="")
EDGE_ID = _env_first("EDGE_ID", default="edge-1")
DEFAULT_FACE_DB_PATH = str(ROOT / "face_embeddings.json")
DEFAULT_EDGE_CONFIG_PATH = str(ROOT / "edge_config.json")
DEFAULT_SCREENSHOT_DIR = str(ROOT / "screenshots")
FACE_DB_PATH = os.getenv("FACE_DB_PATH", DEFAULT_FACE_DB_PATH)
FACE_DISTANCE_THRESHOLD = float(os.getenv("FACE_DISTANCE_THRESHOLD", "0.47"))
COMMAND_POLL_INTERVAL = int(os.getenv("COMMAND_POLL_INTERVAL", "5"))
SCREENSHOT_DIR = os.getenv("SCREENSHOT_DIR", DEFAULT_SCREENSHOT_DIR)  # 저장 디렉토리
EDGE_CONFIG_PATH = os.getenv("EDGE_CONFIG_PATH", DEFAULT_EDGE_CONFIG_PATH)
AUTO_VISITOR_TTS_TEXT = os.getenv("AUTO_VISITOR_TTS_TEXT", "잠시만 기다려 주세요.")
try:
    AUTO_VISITOR_TTS_COOLDOWN_SECONDS = float(os.getenv("AUTO_VISITOR_TTS_COOLDOWN_SECONDS", "30"))
except Exception:
    AUTO_VISITOR_TTS_COOLDOWN_SECONDS = 30.0
try:
    PERSON_PRESENCE_GRACE_SECONDS = float(os.getenv("PERSON_PRESENCE_GRACE_SECONDS", "1.5"))
except Exception:
    PERSON_PRESENCE_GRACE_SECONDS = 1.5
_warned_no_token = False


def _parse_bool(v, default=False):
    if v is None:
        return default
    if isinstance(v, bool):
        return v
    s = str(v).strip().lower()
    if s in ("1", "true", "yes", "y", "on"):
        return True
    if s in ("0", "false", "no", "n", "off"):
        return False
    return default


class EdgeConfig:
    def __init__(self, path):
        self.path = Path(path)
        self.lock = threading.Lock()
        self.data = {
            "welcome_enabled": True,
            "auto_visitor_tts_enabled": False,
            "auto_visitor_tts_text": AUTO_VISITOR_TTS_TEXT,
        }
        self._load()

    def _load(self):
        try:
            if not self.path.exists():
                return
            with open(self.path, "r") as f:
                loaded = json.load(f)
            if isinstance(loaded, dict):
                self.data.update(loaded)
            print(f"⚙️  EdgeConfig loaded: {self.path}")
        except Exception as e:
            print(f"⚠️  EdgeConfig load failed: {e}")

    def _save(self):
        try:
            self.path.parent.mkdir(parents=True, exist_ok=True)
            with open(self.path, "w") as f:
                json.dump(self.data, f, indent=2, ensure_ascii=False)
        except Exception as e:
            print(f"⚠️  EdgeConfig save failed: {e}")

    def set_bool(self, key, value):
        with self.lock:
            self.data[key] = bool(value)
            self._save()

    def get_bool(self, key, default=False):
        with self.lock:
            return _parse_bool(self.data.get(key), default=default)

    def get_text(self, key, default=""):
        with self.lock:
            v = self.data.get(key)
            return str(v) if v is not None else default


class Speaker:
    """간단한 TTS/사이렌 헬퍼. pyttsx3 가 없으면 콘솔만 출력."""

    def __init__(self):
        self.lock = threading.Lock()
        self.engine = None
        self.fallback_cmd = None  # e.g., macOS 'say' or linux 'espeak'
        self.backend = os.getenv("TTS_BACKEND", "auto").strip().lower() or "auto"  # auto|cli|pyttsx3
        self.voice = os.getenv("TTS_VOICE", "").strip() or None
        self.debug = os.getenv("TTS_DEBUG") in ("1", "true", "True")
        try:
            self.dedup_seconds = float(os.getenv("TTS_DEDUP_SECONDS", "2"))
        except Exception:
            self.dedup_seconds = 2.0
        self._last_text = None
        self._last_at = 0.0
        self.rate = None
        self.volume = None
        try:
            v = os.getenv("TTS_RATE")
            self.rate = int(v) if v is not None and str(v).strip() else None
        except Exception:
            self.rate = None
        try:
            v = os.getenv("TTS_VOLUME")
            self.volume = float(v) if v is not None and str(v).strip() else None
        except Exception:
            self.volume = None
        try:
            import pyttsx3

            self.engine = pyttsx3.init()
            print("🔊 TTS enabled (pyttsx3)")
            try:
                if self.volume is not None:
                    self.engine.setProperty("volume", max(0.0, min(1.0, float(self.volume))))
                else:
                    self.engine.setProperty("volume", 1.0)
            except Exception:
                pass
            try:
                if self.rate is not None:
                    self.engine.setProperty("rate", int(self.rate))
            except Exception:
                pass
        except Exception as e:
            print(f"⚠️  TTS disabled (pyttsx3 unavailable): {e}")

        # prepare fallback CLI TTS if available
        for cmd in ("say", "espeak"):
            if shutil.which(cmd):
                self.fallback_cmd = cmd
                print(f"ℹ️  TTS fallback enabled via '{cmd}'")
                break

    def _contains_hangul(self, text):
        return bool(re.search(r"[가-힣]", str(text)))

    def _cli_default_voice(self, text):
        if self.voice:
            return self.voice, True  # user-configured
        if self.fallback_cmd == "say" and self._contains_hangul(text):
            return "Yuna", False  # best-effort on macOS
        if self.fallback_cmd == "espeak" and self._contains_hangul(text):
            return "ko", False  # best-effort on Linux
        return None, False

    def _run_cli_tts(self, text, voice=None):
        if not self.fallback_cmd:
            return False
        cmd = [self.fallback_cmd]
        if self.fallback_cmd == "say":
            if voice:
                cmd += ["-v", voice]
            if self.rate is not None:
                cmd += ["-r", str(int(self.rate))]
            cmd.append(text)
        elif self.fallback_cmd == "espeak":
            if voice:
                cmd += ["-v", voice]
            if self.rate is not None:
                cmd += ["-s", str(int(self.rate))]
            if self.volume is not None:
                amp = max(0, min(200, int(float(self.volume) * 200)))
                cmd += ["-a", str(amp)]
            cmd.append(text)
        else:
            cmd.append(text)
        try:
            subprocess.run(cmd, check=True, text=True, capture_output=True)
            return True
        except subprocess.CalledProcessError as e:
            if self.debug:
                stderr = (e.stderr or "").strip()
                print(f"⚠️  CLI TTS failed ({self.fallback_cmd}): rc={e.returncode} cmd={cmd} stderr={stderr}")
            return False

    def _speak_cli(self, text):
        if not self.fallback_cmd:
            return False
        voice, is_user_voice = self._cli_default_voice(text)
        if voice:
            ok = self._run_cli_tts(text, voice=voice)
            if ok:
                return True
            # If we auto-picked a voice (e.g., Yuna) and it failed, retry without it.
            if not is_user_voice:
                return self._run_cli_tts(text, voice=None)
            return False
        return self._run_cli_tts(text, voice=None)

    def _speak_engine(self, text):
        if not self.engine:
            return False
        try:
            self.engine.say(text)
            self.engine.runAndWait()
            return True
        except Exception as e:
            print(f"⚠️  TTS speak failed: {e} | text={text}")
            return False

    def speak(self, text, force_cli=False, bypass_dedup=False):
        if not text:
            return
        with self.lock:
            now = time.time()
            if not bypass_dedup:
                if (
                    self.dedup_seconds > 0
                    and self._last_text == text
                    and (now - self._last_at) < float(self.dedup_seconds)
                ):
                    if self.debug:
                        print(f"ℹ️  TTS dedup skipped: {text}")
                    return
            self._last_text = text
            self._last_at = now

            if force_cli:
                if self._speak_cli(text):
                    return
                if self._speak_engine(text):
                    return
                print(f"[TTS disabled] {text}")
                return

            if self.backend == "cli":
                if self._speak_cli(text):
                    return
                if self._speak_engine(text):
                    return
            elif self.backend == "pyttsx3":
                if self._speak_engine(text):
                    return
                if self._speak_cli(text):
                    return
            else:  # auto
                # Prefer CLI if available (pyttsx3 can be silent depending on host audio setup)
                if self.fallback_cmd and self._speak_cli(text):
                    return
                if self._speak_engine(text):
                    return
                if self.fallback_cmd and self._speak_cli(text):
                    return

            print(f"[TTS disabled] {text}")

    def siren(self):
        msg = "경고! 경고! 경고! 침입자가 감지되었습니다. 경고! 경고! 경고! 침입자가 감지되었습니다. 경고! 경고! 경고! 침입자가 감지되었습니다."
        # pyttsx3 는 환경에 따라 "말은 되는데 소리가 안 나는" 경우가 있어,
        # 가능한 경우 CLI TTS(say/espeak)를 우선 사용한다.
        if self.fallback_cmd:
            for _ in range(2):
                self.speak(msg, force_cli=True, bypass_dedup=True)
                time.sleep(0.2)
            return
        if self.engine:
            self.speak(msg, bypass_dedup=True)
            return
        for _ in range(3):
            print("🚨🚨🚨 " + msg)
            time.sleep(0.5)


class FaceDB:
    """로컬 얼굴 임베딩 관리/매칭."""

    def __init__(self, path, threshold=0.47):
        self.path = Path(path)
        self.threshold = threshold
        self.encodings = []
        self.names = []
        self.labels = []
        self.enabled = False
        try:
            import face_recognition  # noqa: F401

            self.face_recognition = face_recognition
            self.enabled = True
        except Exception as e:
            print(f"⚠️  face_recognition 라이브러리 없음/로드 실패: {e}")
            self.face_recognition = None
        self._load()

    def _load(self):
        if not self.enabled:
            return
        if not self.path.exists():
            return
        try:
            with open(self.path, "r") as f:
                data = json.load(f)
            for item in data:
                self.names.append(item.get("name", "unknown"))
                self.labels.append(item.get("label", "friend"))
                self.encodings.append(np.array(item.get("encoding", []), dtype="float32"))
            print(f"📚 FaceDB loaded {len(self.encodings)} embeddings from {self.path}")
        except Exception as e:
            print(f"⚠️  FaceDB load failed: {e}")

    def _save(self):
        if not self.enabled:
            return
        try:
            payload = []
            for name, label, enc in zip(self.names, self.labels, self.encodings):
                payload.append({"name": name, "label": label, "encoding": enc.tolist()})
            with open(self.path, "w") as f:
                json.dump(payload, f, indent=2)
            print(f"💾 FaceDB saved to {self.path} (total {len(payload)})")
        except Exception as e:
            print(f"⚠️  FaceDB save failed: {e}")

    def match(self, image_bgr):
        """
        Returns dict:
          matched: bool
          label/name/distance when matched
          encoding: np.array (first face) for potential registration
        """
        if not self.enabled or self.face_recognition is None:
            return {"matched": False, "encoding": None}
        try:
            rgb = cv2.cvtColor(image_bgr, cv2.COLOR_BGR2RGB)
            encodings = self.face_recognition.face_encodings(rgb)
            if not encodings:
                return {"matched": False, "encoding": None}
            encoding = encodings[0]
            if not self.encodings:
                return {"matched": False, "encoding": encoding}
            distances = self.face_recognition.face_distance(self.encodings, encoding)
            idx = int(np.argmin(distances))
            dist = float(distances[idx])
            if dist <= self.threshold:
                return {
                    "matched": True,
                    "label": self.labels[idx],
                    "name": self.names[idx],
                    "distance": dist,
                    "encoding": encoding,
                }
            return {"matched": False, "encoding": encoding, "distance": dist}
        except Exception as e:
            print(f"⚠️  Face match failed: {e}")
            return {"matched": False, "encoding": None}

    def add(self, name, label, encoding):
        if not self.enabled:
            print("⚠️  FaceDB disabled, cannot add embedding")
            return
        self.names.append(name)
        self.labels.append(label)
        self.encodings.append(np.array(encoding, dtype="float32"))
        self._save()


class RecognitionState:
    """스레드 간 unknown 얼굴 임베딩 전달용."""

    def __init__(self):
        self.lock = threading.Lock()
        self.last_unknown_encoding = None

    def set_unknown(self, encoding):
        if encoding is None:
            return
        with self.lock:
            self.last_unknown_encoding = np.array(encoding, dtype="float32")

    def pop_unknown(self):
        with self.lock:
            enc = self.last_unknown_encoding
            self.last_unknown_encoding = None
            return enc


class CommandPoller(threading.Thread):
    """서버 command 큐를 주기적으로 폴링해 Edge 동작 실행."""

    def __init__(self, speaker, face_db, state, config, interval=5):
        super().__init__(daemon=True)
        self.speaker = speaker
        self.face_db = face_db
        self.state = state
        self.config = config
        self.interval = interval

    def run(self):
        headers = {"Authorization": f"Token {SERVER_TOKEN}", "Accept": "application/json"}
        url = f"{SERVER_URL}/api_root/command/pending/?edge_id={EDGE_ID}"
        while True:
            try:
                res = requests.get(url, headers=headers, timeout=10)
                if res.status_code != 200:
                    print(f"⚠️  command poll HTTP {res.status_code}: {res.text}")
                else:
                    cmds = res.json()
                    for cmd in cmds:
                        action = cmd.get("action")
                        text = cmd.get("text", "")
                        if action == "intruder_alert":
                            print("🚨 command: intruder_alert")
                            self.speaker.siren()
                        elif action == "play_tts":
                            print(f"🔊 command: play_tts '{text}'")
                            self.speaker.speak(text, force_cli=True)
                        elif action == "register_friend":
                            name = text or "friend"
                            enc = self.state.pop_unknown()
                            if enc is None:
                                print("⚠️  register_friend: no cached unknown face to register")
                            else:
                                self.face_db.add(name=name, label="friend", encoding=enc)
                                self.speaker.speak(f"{name} 등록 완료")
                        elif action == "set_welcome_enabled":
                            enabled = _parse_bool(text, default=True)
                            self.config.set_bool("welcome_enabled", enabled)
                            print(f"⚙️  config: welcome_enabled={enabled}")
                        elif action == "set_auto_visitor_tts_enabled":
                            enabled = _parse_bool(text, default=False)
                            self.config.set_bool("auto_visitor_tts_enabled", enabled)
                            print(f"⚙️  config: auto_visitor_tts_enabled={enabled}")
                        else:
                            print(f"ℹ️  Unknown command action: {action}")
            except Exception as e:
                print(f"⚠️  command poll failed: {e}")
            time.sleep(self.interval)


def upload_detection(image_path, label, confidence, person_name=None, bbox=None):
    """감지 결과를 서버에 업로드"""
    global _warned_no_token
    try:
        if not SERVER_TOKEN:
            if not _warned_no_token:
                print("⚠️  업로드 스킵: SERVER_TOKEN 미설정 (export SERVER_TOKEN=... 또는 edge/.env에 설정)")
                _warned_no_token = True
            return False
        api_url = f"{SERVER_URL}/api_root/Post/"
        headers = {"Authorization": f"Token {SERVER_TOKEN}"}

        mapped_label = label or "unknown"

        with open(image_path, "rb") as img_file:
            files = {
                "image": img_file,
                "title": (None, f"Detection: {label}"),
                "text": (None, f"Confidence: {confidence:.2f}"),
                "label": (None, mapped_label),
                "edge_id": (None, EDGE_ID),
            }
            if person_name:
                files["person_name"] = (None, person_name)
            if bbox and len(bbox) == 4:
                x1, y1, x2, y2 = bbox
                files["bbox_x1"] = (None, str(int(x1)))
                files["bbox_y1"] = (None, str(int(y1)))
                files["bbox_x2"] = (None, str(int(x2)))
                files["bbox_y2"] = (None, str(int(y2)))

            response = requests.post(api_url, headers=headers, files=files)
            if response.status_code in [200, 201]:
                result = response.json()
                print(f"✅ {label:10} (conf:{confidence:.2f}) → Post ID {result['id']}")
                return True
            else:
                print(f"❌ {label:10} → HTTP {response.status_code}")
                try:
                    print(f"   응답: {response.json()}")
                except Exception:
                    print(f"   응답: {response.text}")
                return False
    except Exception as e:
        print(f"❌ 업로드 에러: {e}")
        return False


def main():
    # 모델 로드
    print("🔄 YOLOv5 모델 로드 중...")
    device = torch.device("cpu")
    model = DetectMultiBackend("yolov5s.pt", device=device, dnn=False, data="data/coco128.yaml", fp16=False)
    stride, names, pt = model.stride, model.names, model.pt
    imgsz = 640

    # 스크린샷 디렉토리 생성
    Path(SCREENSHOT_DIR).mkdir(parents=True, exist_ok=True)
    print(f"📷 스크린샷 저장: {SCREENSHOT_DIR} (사람 수 변화 시)")

    # 얼굴 DB / 음성 / 커맨드 폴러 준비
    speaker = Speaker()
    face_db = FaceDB(FACE_DB_PATH, threshold=FACE_DISTANCE_THRESHOLD)
    recog_state = RecognitionState()
    config = EdgeConfig(EDGE_CONFIG_PATH)
    token_preview = SERVER_TOKEN[:6] + "..." if SERVER_TOKEN else "none"
    print(f"🌐 Command poller target: {SERVER_URL} (edge_id={EDGE_ID}, token={token_preview})")
    if SERVER_TOKEN:
        poller = CommandPoller(speaker, face_db, recog_state, config, interval=COMMAND_POLL_INTERVAL)
        poller.start()
    else:
        print("⚠️  SERVER_TOKEN 미설정: command 폴링/업로드 비활성화")

    # 웹캠 시작
    print("📹 웹캠 시작...")
    dataset = LoadStreams("0", img_size=imgsz, stride=stride, auto=pt, vid_stride=1)

    person_snapshots = {}  # 사람별 최신 크롭 이미지/메타 저장
    last_seen_people = {}  # person_key -> last_seen (epoch seconds)
    last_auto_visitor_tts_at = 0.0
    
    # 사람 수 변화 감지: 사람이 추가되거나 제거될 때만 반응
    previous_people = set()  # 이전 프레임에서 감지된 사람들

    print("✅ 준비 완료! 감지 시작...\n")

    for path, im, im0s, vid_cap, s in dataset:
        # 추론
        im = torch.from_numpy(im).to(device)
        im = im.float() / 255.0
        if len(im.shape) == 3:
            im = im[None]

        pred = model(im, augment=False, visualize=False)
        pred = non_max_suppression(pred, 0.5, 0.45, classes=None, agnostic=False, max_det=1000)

        # 현재 프레임 초기화
        seen_people = set()
        frame_ts = time.time()

        # 결과 처리
        for i, det in enumerate(pred):
            im0 = im0s[i].copy()

            if len(det):
                # 박스 스케일 조정
                det[:, :4] = scale_boxes(im.shape[2:], det[:, :4], im0.shape).round()

                # 각 감지된 객체 처리
                for *xyxy, conf, cls in reversed(det):
                    label_name = names[int(cls)]
                    confidence = float(conf)
                    if label_name != "person":
                        continue

                    # 얼굴 매칭/사람 목록 갱신 (업로드는 사람 수 변화 시에만)
                    x1, y1, x2, y2 = map(int, xyxy)
                    h, w = im0.shape[:2]
                    x1 = max(0, min(x1, w - 1))
                    y1 = max(0, min(y1, h - 1))
                    x2 = max(0, min(x2, w))
                    y2 = max(0, min(y2, h))
                    crop_img = im0[max(0, y1) : min(im0.shape[0], y2), max(0, x1) : min(im0.shape[1], x2)]

                    matched_label = "unknown"
                    person_name = None
                    person_key = "unknown"
                    if crop_img.size > 0:
                        match_info = face_db.match(crop_img)
                        if match_info.get("matched"):
                            matched_label = match_info.get("label", "unknown")
                            person_name = match_info.get("name") or None
                            person_key = person_name or "unknown"
                        else:
                            recog_state.set_unknown(match_info.get("encoding"))

                    seen_people.add(person_key)
                    last_seen_people[person_key] = frame_ts

                    # 사람별 최신 스냅샷 저장 (owner도 저장하지만 업로드 시 필터)
                    if crop_img.size > 0:
                        person_snapshots[person_key] = {
                            "img": im0.copy(),  # 전체 프레임 업로드용
                            "label": matched_label,
                            "confidence": confidence,
                            "name": person_name,
                            "bbox": (x1, y1, x2, y2),
                        }

        now = time.time()
        if PERSON_PRESENCE_GRACE_SECONDS and PERSON_PRESENCE_GRACE_SECONDS > 0:
            current_people = {
                person for person, last_seen in last_seen_people.items() if (now - float(last_seen)) <= PERSON_PRESENCE_GRACE_SECONDS
            }
        else:
            current_people = seen_people

        # 사람 수 변화 감지
        if current_people != previous_people:
            # 스크린샷: 사람 수 변화 시 저장
            timestamp = time.strftime("%Y%m%d_%H%M%S")
            screenshot_path = os.path.join(SCREENSHOT_DIR, f"screenshot_{timestamp}.jpg")
            frame_for_shot = im0s[0] if isinstance(im0s, list) else im0s
            cv2.imwrite(screenshot_path, frame_for_shot)
            print(f"📸 스크린샷 저장: {screenshot_path}")

            # 새로 추가된 사람
            new_people = current_people - previous_people
            if new_people:
                for person in new_people:
                    print(f"✅ 새로운 사람 감지: {person}")
                    snap = person_snapshots.get(person)
                    matched_label = snap.get("label") if snap else None
                    if matched_label == "owner" and config.get_bool("welcome_enabled", default=True):
                        speaker.speak(f"{person}님, 반갑습니다")
                    if person == "unknown" and config.get_bool("auto_visitor_tts_enabled", default=False):
                        if (now - float(last_auto_visitor_tts_at)) >= float(AUTO_VISITOR_TTS_COOLDOWN_SECONDS):
                            speaker.speak(config.get_text("auto_visitor_tts_text", AUTO_VISITOR_TTS_TEXT))
                            last_auto_visitor_tts_at = now

                    # 사람 추가 시에만 업로드 (owner는 제외)
                    if snap and snap.get("label") != "owner":
                        temp_path = f"/tmp/yolo_{int(time.time())}_{snap.get('label', 'unknown')}.jpg"
                        try:
                            cv2.imwrite(temp_path, snap["img"])  # 전체 프레임 저장
                            upload_detection(
                                temp_path,
                                snap.get("label", "unknown"),
                                snap.get("confidence", 0.0),
                                person_name=snap.get("name"),
                                bbox=snap.get("bbox"),
                            )
                        finally:
                            if os.path.exists(temp_path):
                                os.remove(temp_path)

            # 나간 사람
            left_people = previous_people - current_people
            if left_people:
                for person in left_people:
                    print(f"👋 사람 떠남: {person}")
                    # 메모리 관리: 떠난 사람 스냅샷 제거
                    person_snapshots.pop(person, None)
                    last_seen_people.pop(person, None)

            # 현재 상태 업데이트
            previous_people = current_people.copy()
            print(f"📊 현재 감지된 사람: {current_people if current_people else '없음'}")

        # 화면 표시
        frame_for_ui = im0s[0] if isinstance(im0s, list) else im0s
        cv2.imshow("YOLOv5 Detection", frame_for_ui)
        if cv2.waitKey(1) & 0xFF == ord("q"):
            cv2.destroyAllWindows()
            return


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("\n⏹️  프로그램 종료")
        cv2.destroyAllWindows()
