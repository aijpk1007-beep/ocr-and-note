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
