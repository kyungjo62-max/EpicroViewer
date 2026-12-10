# epicro 상태 (Android)

epicro.kr 상태 화면 조회 전용 앱.

## 기능
- 첫 실행: 키 링크(https://epicro.kr/join/...) 입력 → 앱 안에서 로그인 → 로그인 유지
- 시작 화면: 상태(#status)
- 1분마다 자동 새로고침 (메뉴에서 끄기/켜기, 원격 중에는 멈춤)
- 원격 꺼짐: 백그라운드에서 멈춤, 돌아오면 즉시 새로고침
- 원격 켜짐: 백그라운드에서도 연결 유지(상단 알림), 5분 넘으면 '원격 켜짐' 알림
- 메뉴: 새로고침 / 상태 화면 / 다시 로그인 / 로그아웃
- epicro.kr 밖 링크는 외부 브라우저로 열림
- 앱 시작 시 GitHub 최신 릴리스 확인 → 새 버전이면 바로 업데이트 (메뉴: 업데이트 확인)

## 빌드
### A. Android Studio
1. 폴더 열기 → Gradle Sync
2. Build > Build APK(s)
3. app/build/outputs/apk/ 의 APK를 폰으로 옮겨 설치

### B. GitHub Actions (PC 없이)
1. 이 폴더를 비공개 GitHub 저장소에 올림
2. Actions 탭 → Build APK 실행
3. 완료 후 Artifacts의 epicro-apk 다운로드 → 압축 해제 → 폰에서 설치

## 설치
폰 설정에서 "출처를 알 수 없는 앱 설치"를 해당 파일 앱/브라우저에 허용.

## 보안
- 키 링크는 앱 내부 저장소에만 저장 (백업 꺼짐)
- 키 링크와 APK를 다른 사람에게 공유하지 말 것

## 자동 업데이트
- main에 push → Actions가 빌드 후 릴리스 v{빌드번호} 생성 → 앱이 감지
- 저장소가 공개여야 앱이 릴리스를 받을 수 있음
- 업데이트 설치에는 고정 서명키 필요: Settings > Secrets and variables > Actions 에 KEYSTORE_B64(키스토어 base64), KEYSTORE_PASS 등록
