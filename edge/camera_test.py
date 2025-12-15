import cv2
import time

cap = cv2.VideoCapture(0)
print('cap.isOpened():', cap.isOpened())
for i in range(10):
    ret, frame = cap.read()
    print(f'frame {i}: ret={ret}, shape={None if frame is None else frame.shape}')
    time.sleep(0.1)
cap.release()
print('done')
