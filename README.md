# Tempo

Tempo는 세트 사이 휴식을 관리하는 안드로이드 운동 타이머예요. 잠금 시간이 10초 이상인 상태에서 잠금을 해제하면 다음 휴식이 시작돼요. 알림에서 남은 휴식과 전체 운동 시간을 확인하거나 휴식을 건너뛸 수 있어요.

- Android 9 이상
- 기본 휴식 90초, 분·초 설정 가능
- 휴식 종료 시 진동과 화면 위 팝업
- 운동 기록 달력

## 빌드

JDK 17과 Android SDK 36을 설치한 뒤 루트에서 `./gradlew :app:assembleDebug`를 실행하세요.

## 디자인

[Tempo Studio.pen](Tempo%20Studio.pen)을 pen.dev에서 열면 됩니다. 알림 시안에 연결된 이미지 리소스는 `design-assets/`에 있습니다.
