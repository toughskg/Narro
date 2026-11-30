# Narro

Narro는 단말의 텍스트 파일을 Android 시스템 음성으로 읽어 주는 Kotlin·Jetpack Compose 앱입니다. 현재 저장소에는 설계서 v0.5를 기준으로 동작하는 Android MVP가 포함되어 있습니다.

## 구현 범위

- UTF-8, EUC-KR 계열, UTF-16LE/BE 텍스트 가져오기와 UTF-8 정규화
- MHT/MHTML 웹 보관 파일에서 MIME 인코딩을 해석해 HTML 본문을 추출하고 읽기용 UTF-8 `.txt` 문서로 등록 (이미지·스크립트 제외, 외부 접속 없음)
- MHT 원본은 20 MiB, 추출 대상 텍스트/HTML 합계는 4 MiB까지 지원. 본문이 없는 이미지 전용 페이지는 등록하지 않음
- 빈 파일, 바이너리, 지원하지 않는 인코딩, 20 MiB 초과 파일 검사
- 일반 텍스트는 전체 파일을 메모리에 올리지 않는 스트리밍 변환과 문장·표시 구간 인덱싱
- Room 기반 문서, 구간, 진행 위치, 북마크 저장
- 이전·현재·다음 3개 구간만 로드하는 Compose 읽기 화면
- Foreground Service와 Android 시스템 TTS를 이용한 백그라운드 재생
- 오디오 포커스 상실, 출력 장치 분리, 알림 재생 제어 처리
- 정상 중지 시 마지막 완료 위치 저장 및 문서 재진입 시 위치 복원
- 현재 발화 문장 자동 추적, 현 위치 이동, 미재생 상태의 문장 더블 탭 시작 위치 선택
- 문서 마지막 발화 완료 후 진행률을 저장하고 문서 목록으로 자동 이동
- 4자리 PIN, Android Keystore HMAC-SHA-256 기반 즉시 검증, 기존 PBKDF2 PIN 자동 전환
- 앱 잠금 해제 시 PIN·실패 제한·PIN 보안 키 초기화, 재활성화 시 새 PIN 등록
- 선택적 생체인증, 읽기 속도 및 시스템 TTS 음성 선택·저장
- 저장 음성 누락 시 같은 언어의 기본 음성으로 전환 및 안내
- 파서·화면·TTS의 공통 문장 인덱스와 발화 입력 길이 제한 처리
- Android Auto Backup 규칙과 보안 데이터 백업 제외
- 시스템 언어 및 Android 앱 언어 설정을 따르는 한국어·영어·중남미 스페인어·브라질 포르투갈어·힌디어·인도네시아어·독일어·프랑스어·일본어·아랍어 UI
- Galaxy S24 Ultra를 포함한 창 너비 기반 적응형 화면

## 개발 환경

- Android Studio 2026.1 계열 권장
- JDK 17 이상
- Android SDK 36
- 최소 지원 버전 Android 8.0(API 26)

저장소에는 Gradle Wrapper가 포함되어 있으므로 별도 Gradle 설치는 필요하지 않습니다.

## 빌드와 검증

Windows:

```powershell
.\gradlew.bat assembleDebug
.\gradlew.bat testDebugUnitTest
.\gradlew.bat lintDebug
```

macOS 또는 Linux:

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew lintDebug
```

디버그 APK는 빌드 후 `app/build/outputs/apk/debug/app-debug.apk`에 생성됩니다.

## 프로젝트 구조

```text
app/src/main/java/com/blueskk/narro/app/
├─ data/         # Room, DataStore, 파일 변환과 구간 파서
├─ domain/       # 앱 모델과 저장소 계약
├─ feature/      # Compose 화면과 화면 상태
├─ playback/     # TTS Foreground Service와 재생 상태
├─ security/     # PIN 검증 레코드와 Keystore HMAC·암호화 키
└─ core/ui/      # 공통 테마
```

상세 요구사항과 설계 결정은 [`narro_design_v3.0.md`](narro_design_v3.0.md), 사용자 메시지 기준은 [`message_ko.md`](message_ko.md)와 [`message_en.md`](message_en.md)를 참고합니다.

## Google Play 배포 파일

`keystore.properties.example`을 `keystore.properties`로 복사한 후 기존 업로드 키의 경로, 별칭과 비밀번호를 로컬에서 입력합니다. 이 파일과 키 파일은 Git에서 제외됩니다. 동일한 값은 `NARRO_UPLOAD_STORE_FILE`, `NARRO_UPLOAD_STORE_PASSWORD`, `NARRO_UPLOAD_KEY_ALIAS`, `NARRO_UPLOAD_KEY_PASSWORD` 환경 변수 또는 Gradle 속성으로도 지정할 수 있습니다.

```powershell
.\gradlew.bat preparePlayBundle
```

서명이 설정되면 `app/build/outputs/verification/Narro-v0.1.1-release.aab`가 생성됩니다. 서명 설정이 없으면 `Narro-v0.1.1-release-unsigned.aab`가 생성되며, 이 파일은 업로드 키로 서명하기 전에는 Play Console 배포에 사용할 수 없습니다. 기존 앱 업데이트라면 콘솔에 등록된 업로드 키와 버전 코드도 확인해야 합니다.

## 실기기 확인 항목

자동 빌드·단위 테스트·Lint와 Galaxy S24 Ultra 에뮬레이터 흐름 검증을 수행합니다. 출시 전에는 Galaxy S24 Ultra 실기기에서 다음 항목을 추가 확인해야 합니다.

- 화면 잠금 및 장시간 백그라운드 TTS 재생
- 유선 이어폰·Bluetooth 장치 분리와 오디오 포커스 전환
- 제조사별 TTS 음성 설치 및 언어 전환
- Google Drive 기기 백업과 복원
- 20 MiB 파일의 메모리·구간 전환 성능 수용 기준
