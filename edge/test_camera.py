#!/usr/bin/env python3
"""
카메라 테스트 스크립트
"""
import cv2

print("카메라 테스트 중...")
cap = cv2.VideoCapture(0)

if not cap.isOpened():
    print("❌ 카메라를 열 수 없습니다. 권한을 확인하세요.")
    exit(1)

print("✅ 카메라 연결됨!")
print(f"- 해상도: {int(cap.get(cv2.CAP_PROP_FRAME_WIDTH))} x {int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT))}")
print(f"- FPS: {cap.get(cv2.CAP_PROP_FPS)}")

# 5개 프레임 테스트
for i in range(5):
    ret, frame = cap.read()
    if ret:
        print(f"프레임 {i+1}: ✅ (shape: {frame.shape})")
    else:
        print(f"프레임 {i+1}: ❌ None")

cap.release()
print("\n✅ 테스트 완료!")
