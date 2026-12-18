# 이름은 바꾸지 않음 (오류 기록 읽기 쉽게). 줄이기만: 매니페스트에 적힌 화면·서비스·수신기는 빌드가 알아서 남기고,
# 어디서도 안 부르는 코드(배포 앱에서는 꺼진 시험 기능 등)는 뺌
-dontobfuscate
# OkHttp 가 있으면 쓰는 선택 라이브러리 (안드로이드엔 없음)
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
