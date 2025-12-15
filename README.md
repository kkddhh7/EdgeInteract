# EdgeInteract

1인 가구 보안/방문자 응대를 목표로, **Edge(웹캠) → Server(Django) → Android**로 이어지는 감지/저장/대응 파이프라인을 구현한 프로젝트입니다.

- Edge PC는 사람을 감지(YOLOv5)하고(선택) 얼굴 매칭(owner/friend)을 수행한 뒤 서버에 업로드합니다.
- Android 앱은 보안 대시보드 형태로 이벤트를 확인하고, 라벨 분류/방문자 안내(TTS)/침입 경보를 실행합니다.
- Server는 이미지/메타데이터 저장과 Edge 명령 큐(Command)를 담당합니다.

## 아키텍처

```
 [Edge PC]  -- POST /api_root/Post/ ------------------>  [Server (Django/DRF)]  <--- GET /api_root/Post/ ---  [Android]
   |                                                    |                           GET /Post/latest_id/
   |<-- GET /api_root/command/pending/?edge_id=... ------|<-- POST /api_root/command/ (TTS/경보/등록) ---------|
   |         (pending → sent 처리)                       |
   +-- 로컬 TTS/사이렌 재생 (pyttsx3 / say / espeak)      +-- media 저장: server/media/ (git 제외)
```

## 폴더 구조
- `edge/`: Edge 디바이스 실행 코드 (YOLOv5 기반 + `edge_upload.py`, `register_owner_face.py`)
- `server/`: Django + DRF API 서버 (Post/Command 모델, Token Auth)
- `android/`: Android 앱 (보안 대시보드, 상세 액션, crop 보기, 알림/이동)

## 주요 기능
- **감지 이벤트 저장**: `unknown/visitor/intruder/friend/owner` 라벨 + `edge_id` + 사람 이름(선택) + bbox(사람 위치) 저장
- **방문자 응대(TTS)**: 앱에서 안내 문구 입력 → 서버에 `play_tts` 큐잉 → Edge가 수신 후 음성 재생
- **침입 경보**: 앱에서 “침입” 처리 → 서버에 `intruder_alert` 큐잉 → Edge가 수신 후 경고/사이렌 재생
- **지인 등록/관리**: Edge 얼굴 DB 기반 owner/friend 매칭 (owner는 환영 TTS 후 업로드 생략 가능)
- **Android 알림/이동**: 앱(포그라운드)에서 `latest_id`로 변화만 확인 → 변경 시 알림 생성, 클릭하면 해당 게시물 상세로 이동

## 실행 방법 (로컬)

### 0) 준비물
- Python 3.x
- Android Studio (에뮬레이터 또는 실기기)
- Edge PC: 웹캠(필수), 스피커(권장)

### 1) 서버 실행 (`server/`)
```bash
cd server
python -m venv venv
venv/bin/pip install -r requirements.txt
venv/bin/python manage.py migrate
venv/bin/python manage.py createsuperuser
venv/bin/python manage.py drf_create_token YOUR_USERNAME   # Token 출력됨
venv/bin/python manage.py runserver 0.0.0.0:8000
```
- Admin: `http://127.0.0.1:8000/admin`
- API Root: `http://127.0.0.1:8000/api_root/`

### 2) Edge 실행 (`edge/`)
1) 의존성 설치
```bash
cd edge
python -m venv venv
venv/bin/pip install -r requirements.txt
```

2) (선택) 집주인(owner) 얼굴 등록
```bash
venv/bin/python register_owner_face.py
```

3) 환경 변수 설정 후 실행
```bash
export SERVER_URL="http://127.0.0.1:8000"
export SERVER_TOKEN="YOUR_DRF_TOKEN"
export EDGE_ID="edge-1"
venv/bin/python edge_upload.py
```

메모:
- `SERVER_TOKEN`이 비어 있으면 업로드/명령 폴링은 비활성화되고 로컬 감지만 수행합니다.
- 매번 `export`가 번거로우면 `edge/.env` 파일(자동 로드, git 제외)에 아래처럼 저장해도 됩니다:
  ```bash
  SERVER_URL=http://127.0.0.1:8000
  SERVER_TOKEN=YOUR_DRF_TOKEN
  EDGE_ID=edge-1
  ```
- TTS는 `pyttsx3` 우선, macOS `say` / Linux `espeak`가 있으면 fallback으로 사용합니다.

### 3) Android 실행 (`android/`)
1) `android/local.properties`에 서버 정보 추가 (Git에 커밋되지 않음)
```properties
SERVER_URL=http://10.0.2.2:8000
SERVER_TOKEN=YOUR_DRF_TOKEN
EDGE_ID=edge-1
```
- 에뮬레이터: `10.0.2.2` (호스트 PC의 `127.0.0.1:8000`에 연결)
- 실기기: `SERVER_URL=http://<PC_LAN_IP>:8000` 로 설정하고, 서버는 `0.0.0.0:8000`으로 실행

2) Android Studio에서 `android/` 폴더를 열고 실행

## 환경 변수 (Edge)
- `SERVER_URL` (기본 `http://127.0.0.1:8000`)
- `SERVER_TOKEN` (DRF Token, 필수: 업로드/폴링)
- `EDGE_ID` (기본 `edge-1`)
- `FACE_DB_PATH` (기본 `edge/face_embeddings.json`)
- `EDGE_CONFIG_PATH` (기본 `edge/edge_config.json`)
- `SCREENSHOT_DIR` (기본 `edge/screenshots`)
- (선택) TTS 설정
  - `TTS_BACKEND`: `auto`(기본) | `cli` | `pyttsx3`
  - `TTS_VOICE`: 예) macOS `Yuna`, Linux(espeak) `ko`
  - `TTS_RATE`: 말하는 속도(정수)
  - `TTS_VOLUME`: 볼륨(0.0~1.0)
  - `TTS_DEDUP_SECONDS`: 같은 문구 연속 재생 방지(기본 2초)

## API 요약 (Token Auth)
- `GET/POST /api_root/Post/` (이미지 업로드/리스트)
- `GET /api_root/Post/latest_id/?edge_id=edge-1&label=unknown` (변경 체크용: `{ "latest_id": 123 }`)
- `PATCH /api_root/Post/{id}/` (라벨/이름/bbox 수정)
- `POST /api_root/command/` (명령 생성: `play_tts`, `intruder_alert`, `register_friend`, 설정 토글)
- `GET /api_root/command/pending/?edge_id=edge-1` (Edge가 pending을 가져가며 sent 처리)

## 개발용 초기화
### 서버 DB 초기화 (sqlite)
```bash
cd server
rm -f db.sqlite3
venv/bin/python manage.py migrate
```

### 업로드 이미지 삭제
- `server/media/` 폴더를 삭제하면 됩니다. (git에서 제외됨)

## 보안/주의 사항
- `SERVER_TOKEN`은 코드/README에 하드코딩하지 않습니다. Edge는 환경 변수, Android는 `local.properties`로 관리합니다.

## 트러블슈팅
- (Android 에뮬레이터) 서버가 안 붙으면 `SERVER_URL=http://10.0.2.2:8000`인지 확인하세요.
- (401) Token 인증 오류면 `SERVER_TOKEN`이 올바른지, 서버가 실행 중인지 확인하세요.
- (TTS 무음) 환경에 따라 `pyttsx3`가 무음일 수 있어, 가능한 경우 `say`/`espeak` fallback을 사용합니다.
- `ModuleNotFoundError: No module named 'cv2'`: 보통 `server/venv`를 활성화한 상태에서 `edge_upload.py`를 실행한 경우입니다. `edge/venv`를 사용하세요.
  ```bash
  cd edge
  source venv/bin/activate
  python edge_upload.py
  ```
  - 프로젝트 폴더를 이동/이름변경한 뒤 가상환경이 꼬이면(activate/pip가 옛 경로를 가리킴) `edge/venv`를 삭제 후 재생성하는 게 가장 확실합니다:
    ```bash
    cd edge
    rm -rf venv
    python3 -m venv venv
    venv/bin/python -m pip install -r requirements.txt
    ```

## 라이선스/출처
- `edge/`는 Ultralytics YOLOv5를 기반으로 하며, 상세 라이선스는 `edge/LICENSE`를 따릅니다.
