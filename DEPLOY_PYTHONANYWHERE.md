# PythonAnywhere 배포 가이드

이 문서는 `MobileWebProject_Common02` 저장소(루트: `term2`)에 있는 Django 앱(`PhotoBlogServer`)을 PythonAnywhere에 배포하는 단계별 지침입니다.

중요: 이 가이드는 PythonAnywhere 계정에 직접 콘솔로 접속하여 수행하는 것을 전제로 합니다. 저장소는 이미 GitHub(`https://github.com/kkddhh7/MobileWebProject_Common02.git`)에 푸시되어 있어야 합니다.

1) PythonAnywhere Bash 콘솔에서(웹 대시보드 → Consoles → Bash):

```bash
# 작업 디렉터리로 이동(또는 clone 후 이동)
git clone https://github.com/kkddhh7/MobileWebProject_Common02.git
cd MobileWebProject_Common02/PhotoBlogServer

# (선택) 가상환경 생성 및 활성화 - Python 버전은 PythonAnywhere에서 지원하는 버전을 사용하세요
python3.11 -m venv ~/virtualenvs/photoblog-venv
source ~/virtualenvs/photoblog-venv/bin/activate

# 의존성 설치: requirements.txt가 루트에 없다면 아래 패키지들을 설치하세요
pip install --upgrade pip
pip install django==5.2.7 djangorestframework pillow
# 필요에 따라 추가 패키지(예: gunicorn)는 선택

# (이미 로컬에서 DB와 미디어가 있다면) 마이그레이션 및 정적파일 수집
python manage.py migrate
python manage.py collectstatic --noinput

# 관리자 계정이 필요하면 생성
python manage.py createsuperuser

# 토큰 생성(예: yolo_api 계정이 이미 있으면)
python manage.py drf_create_token yolo_api
```

2) Web 탭 설정 (PythonAnywhere 웹 UI)
- **Source code**: `/home/yourusername/MobileWebProject_Common02/PhotoBlogServer` 로 설정
- **Virtualenv**: 위에서 만든 `~/virtualenvs/photoblog-venv` 경로로 설정
- **WSGI configuration file**: `PhotoBlogServer/mysite/wsgi.py`를 사용하도록 설정(웹 UI에서 경로 지정)

3) Django 설정(로컬에서 미리 점검 권장)
- `PhotoBlogServer/mysite/settings.py`에서 `ALLOWED_HOSTS`에 PythonAnywhere 도메인을 추가하세요:

```py
ALLOWED_HOSTS = ['0501kdh7.pythonanywhere.com', 'yourusername.pythonanywhere.com']
```

- `STATIC_ROOT`와 `MEDIA_ROOT`가 적절히 설정되어 있는지 확인하세요. 예:

```py
STATIC_ROOT = BASE_DIR / 'staticfiles'
MEDIA_ROOT = BASE_DIR / 'media'
```

4) 정적/미디어 URL 매핑 (PythonAnywhere Web → Static files)
- URL `/static/` → 경로 `/home/yourusername/MobileWebProject_Common02/PhotoBlogServer/staticfiles`
- URL `/media/`  → 경로 `/home/yourusername/MobileWebProject_Common02/PhotoBlogServer/media`

5) 배포 후 확인
- 웹 UI에서 Reload를 클릭
- 브라우저에서 `https://0501kdh7.pythonanywhere.com/` 접속 확인
- API 엔드포인트 확인: `https://0501kdh7.pythonanywhere.com/api_root/Post/`

6) 추가 팁 및 주의사항
- 데이터베이스: `db.sqlite3`를 그대로 사용해도 동작하지만, 파일 권한/경로 문제에 유의하세요. (프로덕션에서는 RDS나 MySQL 사용 권장)
- 모델/미디어 파일: 리포지토리에 대용량 모델(`.pt`)이나 이미지가 포함된 경우 저장소 크기가 커지므로 Git LFS 사용을 권장합니다.
- GitHub에서 변경한 내용을 배포 서버에 반영하려면 PythonAnywhere 콘솔에서 `git pull`을 실행하세요.
- 토큰 관련: DRF Token이 필요하면 `python manage.py drf_create_token <username>`으로 토큰을 발급하거나 `python manage.py shell`로 Token 객체를 생성하세요.

문제가 생기면 콘솔 로그(nginx/gunicorn 에러, Django 에러로그)를 복사해서 알려주시면 더 도와드리겠습니다.

---
작성: 자동 생성된 배포 가이드 (간단 요약)
