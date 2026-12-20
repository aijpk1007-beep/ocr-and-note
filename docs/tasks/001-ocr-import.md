# 작업 001 · gongmu-hub OCR 가져오기

gongmu-hub(`aijpk1007-beep/gongmu-hub`) main `feba5a6` 기준 작업 021·022의 OCR 코드를 이 저장소로 옮겼다. 패키지는 `kr.gongmu.hub` → `kr.ocrnote`, `kr.gongmu.core` → `kr.ocrnote.core`.

| 가져온 파일 | 원래 위치 | 내용 |
|---|---|---|
| `core/.../scan/TextLayout.kt` (+테스트) | `core/.../scan/` | 인식 줄 상자 → PDF 좌표·글자 크기 |
| `app/.../scan/OcrRunner.kt` | `app/.../scan/` | ML Kit 한글 인식 모델 준비·실행 |
| `app/.../scan/ScanPdfBuilder.kt` (+테스트) | 〃 | 사진 + 보이지 않는 글자층 PDF 만들기 (PDFBox, 나눔고딕) |
| `app/.../scan/PdfOcr.kt` (+테스트) | 〃 | 기존 PDF의 그림 쪽에만 글자층 입히기 |
| `app/.../ui/scan/ScanScreen.kt` | `app/.../ui/scan/` | 문서 스캐너, 쪽 순서·삭제, 저장 화면 |
| `app/src/main/assets/fonts/` | 〃 | 나눔고딕 + OFL 라이선스 |

새로 만든 것: Gradle 설정(core·app 두 모듈), `MainActivity`(임시로 스캔 화면만), `ui/Common.kt`(SectionTitle·Muted·PrimaryButton·Palette 일부), CI·Codex·Gemini 워크플로.
가져오지 않은 것: gongmu-hub의 다른 기능(근무·급여·법령 등), Roborazzi 화면 캡처 테스트, 앱 아이콘.

## 검증
- `./gradlew check`: core TextLayoutTest, app ScanPdfBuilderTest·PdfOcrTest
- 실기기: 촬영 → PDF 저장 → 다른 PDF 앱에서 글자 검색, PDF 불러와 글자 입히기

### Codex 클라우드 개발 환경

검증 기준 커밋은 `d02d546`이다. 클라우드 환경에는 Temurin JDK 17, Gradle 8.14.3, Android SDK 플랫폼 35, 빌드 도구 35.0.0, Platform-Tools를 설치했다. 환경 설정 초안에 설치 스크립트와 시작 지침을 저장했다. 소유자가 환경 설정을 검토하고 게시하면 이후 채팅에서 이 구성을 사용할 수 있다.

준비된 클라우드 환경에서 저장소 체크아웃을 사용해 다음 명령을 실행한다. 실행 스크립트가 JDK, SDK, Gradle 캐시와 클라우드 프록시를 설정한다.

```sh
cd /workspace/ocr-and-note
bash /workspace/.ocr-note-tools/gradle.sh --continue check assembleDebug
```

- **자동 테스트 통과** — 코어 단위 테스트 3개, 앱 Robolectric 테스트 5개, Android 린트가 통과했다. `app/build/outputs/apk/debug/app-debug.apk`를 생성하고 서명을 검증했다. 테스트 결과는 각 모듈의 `build/test-results/`에서 확인할 수 있다.
- **실행하지 못함** — 이 클라우드 검증에서는 GitHub Actions CI와 릴리스 APK 빌드를 확인하지 않았다. 릴리스 단위 테스트는 저장소 Gradle 설정에 따라 건너뛴다.
- **실기기 확인 필요** — Google Play 서비스가 있는 Android 기기에서 한글 문서를 촬영해 PDF로 저장한 뒤 다른 PDF 앱에서 한글을 검색한다. 기존 이미지 PDF를 불러와 글자층을 추가한 후에도 검색되는지 확인한다.
