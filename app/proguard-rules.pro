# 이름은 바꾸지 않음 (줄이기만). 앱 코드는 전부 그대로 (위젯·서비스·알림이 이름으로 불림)
-dontobfuscate
-keep class kr.ckj.epicro.** { *; }
# OkHttp 가 있으면 쓰는 선택 라이브러리 (안드로이드엔 없음)
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
