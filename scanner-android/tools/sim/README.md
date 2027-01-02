# 자동 스캔 판정 시험 (폰 없이)
합성 장면(어두운/나무/흰 책상 위 종이)으로 DocDetect.kt 와 같은 알고리즘을 파이썬 OpenCV로 돌려 본 것.
`pip install opencv-python-headless numpy` 후 `python3 sim3.py` 등.
- sim2: 종이 모서리 찾기(마스크 3종). sim3: 같은 장 vs 새 장 지문 거리(같은 장 <0.3, 새 장 >0.6, 기준 0.42).
- sim6: 정지 판정(모서리 이동 4px 기준). 손 떨림 1px은 통과, 종이 옮길 때(25px+)는 정지 아님.
