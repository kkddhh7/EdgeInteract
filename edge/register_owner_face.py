#!/usr/bin/env python3
"""
Owner 얼굴 등록 스크립트
웹캠에서 실시간으로 얼굴을 감지하고, owner로 등록
"""

import json
import os
import sys
from pathlib import Path

import cv2
import numpy as np

try:
    import face_recognition
except ImportError:
    print("❌ face_recognition 라이브러리 필요: pip install face-recognition")
    sys.exit(1)

FILE = Path(__file__).resolve()
ROOT = FILE.parent

FACE_DB_PATH = os.getenv("FACE_DB_PATH", str(ROOT / "face_embeddings.json"))
FACE_DISTANCE_THRESHOLD = float(os.getenv("FACE_DISTANCE_THRESHOLD", "0.47"))


def load_existing_db():
    """기존 얼굴 DB 로드"""
    if Path(FACE_DB_PATH).exists():
        try:
            with open(FACE_DB_PATH, "r") as f:
                return json.load(f)
        except Exception as e:
            print(f"⚠️  DB 로드 실패: {e}")
    return []


def save_db(data):
    """얼굴 DB 저장"""
    try:
        with open(FACE_DB_PATH, "w") as f:
            json.dump(data, f, indent=2)
        print(f"✅ {FACE_DB_PATH}에 저장됨 (총 {len(data)}명)")
        return True
    except Exception as e:
        print(f"❌ DB 저장 실패: {e}")
        return False


def main():
    print("=" * 70)
    print("🙂 OWNER 얼굴 등록")
    print("=" * 70)

    name = input("\n👤 등록할 사람 이름 입력 (예: 집주인): ").strip()
    if not name:
        print("❌ 이름을 입력하세요")
        return

    label = "owner"
    print(f"\n📸 웹캠 실행... 얼굴을 선명하게 바라봐주세요")
    print("   등록 시작: SPACE 키 누르기")
    print("   취소: Q 키 누르기\n")

    cap = cv2.VideoCapture(0)
    if not cap.isOpened():
        print("❌ 웹캠을 열 수 없습니다")
        return

    cap.set(cv2.CAP_PROP_FRAME_WIDTH, 640)
    cap.set(cv2.CAP_PROP_FRAME_HEIGHT, 480)

    registered_encoding = None

    while True:
        ret, frame = cap.read()
        if not ret:
            break

        # 얼굴 감지
        rgb_frame = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
        face_locations = face_recognition.face_locations(rgb_frame, model="hog")
        face_encodings = face_recognition.face_encodings(rgb_frame, face_locations)

        # 화면 표시
        display_frame = frame.copy()
        for (top, right, bottom, left), encoding in zip(face_locations, face_encodings):
            # 얼굴 박스
            color = (0, 255, 0)
            cv2.rectangle(display_frame, (left, top), (right, bottom), color, 2)
            cv2.putText(
                display_frame,
                "SPACE to register / Q to quit",
                (left, top - 10),
                cv2.FONT_HERSHEY_SIMPLEX,
                0.5,
                color,
                2,
            )

            registered_encoding = encoding

        face_count = len(face_locations)
        info_text = f"감지된 얼굴: {face_count}개"
        cv2.putText(
            display_frame,
            info_text,
            (10, 30),
            cv2.FONT_HERSHEY_SIMPLEX,
            0.7,
            (0, 0, 255),
            2,
        )

        cv2.imshow("Owner Registration", display_frame)

        key = cv2.waitKey(1) & 0xFF
        if key == ord("q"):
            print("\n❌ 취소되었습니다")
            break
        elif key == ord(" "):  # SPACE
            if registered_encoding is not None:
                print(f"\n✅ {name} (label={label}) 등록 중...")

                # 기존 DB 로드
                db = load_existing_db()

                # 중복 확인
                existing = [p for p in db if p.get("name") == name]
                if existing:
                    print(f"⚠️  {name}이(가) 이미 등록되어 있습니다. 업데이트합니다")
                    db = [p for p in db if p.get("name") != name]

                # 새 얼굴 추가
                db.append(
                    {
                        "name": name,
                        "label": label,
                        "encoding": registered_encoding.tolist(),
                    }
                )

                # 저장
                if save_db(db):
                    print(f"✅ {name}을(를) owner로 등록했습니다!")
                    print("\n📋 등록 완료. 이제 edge_upload.py를 실행할 수 있습니다:")
                    print("   python edge_upload.py")
                break
            else:
                print("\n⚠️  얼굴이 감지되지 않았습니다. 다시 시도하세요")

    cap.release()
    cv2.destroyAllWindows()


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("\n⏹️  취소")
        cv2.destroyAllWindows()
