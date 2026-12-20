대타 작업

# 002 · 노트 앱 8종에서 우리 앱에 가져올 기능

2026-12-20 기준 공개 자료 조사 · 이슈 #8

**첫 버전은 스캔한 교재에 펜으로 쓰고, 검색한 문장에서 원본 페이지로 돌아가는 데 집중하길 권한다.** 예를 들어 태블릿에서 문제 풀이를 적고, 나중에 휴대폰에서 문제의 단어로 찾아보는 흐름이다. 두 기기 사이에는 사용자가 직접 옮길 수 있는 백업 파일이 필요하다. [현재 OCR 범위](../STATUS.md)와 [기기 안 저장 원칙](../../AGENTS.md)을 바탕으로 한 제안이다.

## 표 읽는 법

- ✅는 해당 앱의 한 환경 이상에서 확인, ·는 명시적으로 지원하지 않음, ?는 미확인이다. 표시를 누르면 해당 기능의 근거가 열린다. ?는 공식 설명만으로 판단하기 어려운 경우다.
- [삼성노트](https://www.samsung.com/us/support/answer/ANS10002888/)는 Galaxy, [스타노트](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note)는 Onyx의 StarNote, [노트인](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)·[플렉슬](https://play.google.com/store/apps/details?gl=US&hl=en_US&id=com.flexcil.flexcilnote)·[노트쉘프3](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)는 Android 스토어 중심이다. [노트풀](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)은 Apple판, [노션](https://www.notion.com/en-gb/help/guides/using-database-views)은 서비스 공통 도움말 중심이다.
- 굿노트 6은 [공식 명칭이 현재 Goodnotes](https://support.goodnotes.com/hc/en-us/articles/7104320646799-Goodnotes-FAQs-versions-plans-accounts-and-compatibility)인 제품의 [Apple판](https://apps.apple.com/us/app/goodnotes-6-ai-notes-docs/id1444383602)과 현행 도움말을 비교했다. 6의 최초 출시판이나 Android판에서 전부 된다는 뜻은 아니다. [손글씨 변환](https://support.goodnotes.com/hc/en-us/articles/7353695997199-Convert-handwriting-to-text)은 Android도 명시돼 있다.
- 유료 기능도 포함한다. [노트인 AI](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)는 Pro와 지역 조건이 있고 [노트풀의 손글씨 변환](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)은 iOS 27 이상 실험 기능이다. 한국어 정확도와 속도는 실측하지 않았다. 마지막 열과 장점은 개인 학습에 유용한 정도를 기준으로 한 판단이다.

## 통합 기능표

### 필기

|기능|삼성|스타|굿노트|노트인|노트풀|플렉슬|쉘프3|노션|추천 앱과 이유|
|---|---|---|---|---|---|---|---|---|---|
|펜·형광펜|[✅](https://www.samsung.com/us/support/answer/ANS10002888/)|[✅](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note)|[✅](https://support.goodnotes.com/hc/en-us/articles/7353718249231-Erase-handwriting-and-page-content-with-the-Eraser-tool)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|[✅](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)|[✅](https://support.flexcil.com/hc/en-us/articles/6696626355609-Beginner-s-Guide)|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|?|삼성노트 — S펜 글씨 줄맞춤까지 지원|
|지우개|[✅](https://www.samsung.com/us/support/answer/ANS10002888/)|?|[✅](https://support.goodnotes.com/hc/en-us/articles/7353718249231-Erase-handwriting-and-page-content-with-the-Eraser-tool)|?|[✅](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)|[✅](https://support.flexcil.com/hc/en-us/articles/22731018531225-Memorize-efficiently-with-the-masking-pen-function)|[✅](https://noteshelf-support.fluidtouch.biz/hc/en-us/articles/360046263774-Using-the-Samsung-Galaxy-S-Pen-in-Noteshelf-for-Android)|?|삼성노트 — 획 전체와 일부 지우기를 선택|
|도형 그리기·보정|[✅](https://community.samsung.com/us/conversations/global-content/Dec-25-Samsung-Notes-Updated-Features-Improvements-and-Tips/us_3457468?commentId=us_3467379)|[✅](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note)|[✅](https://support.goodnotes.com/hc/en-us/articles/13682939148943-Draw-shapes-and-build-diagrams-in-Goodnotes)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|[✅](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)|[✅](https://support.flexcil.com/hc/en-us/articles/6696626355609-Beginner-s-Guide)|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|?|굿노트 — 곡선과 도식도 작성|
|올가미 선택|[✅](https://www.samsung.com/us/support/answer/ANS10003634/)|[✅](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note)|[✅](https://support.goodnotes.com/hc/en-us/articles/7353695997199-Convert-handwriting-to-text)|[✅](https://play.google.com/store/apps/details?gl=gb&hl=en&id=com.orion.notein.global)|[✅](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)|[✅](https://support.flexcil.com/hc/en-us/articles/6696626355609-Beginner-s-Guide)|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|?|노트쉘프3 — 이동·크기·색을 함께 수정|
|겹쳐 쓰는 층(레이어)|?|[✅](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note)|?|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|[✅](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)|?|?|?|노트풀 — 층마다 숨김과 순서 변경|

### 페이지·문서

|기능|삼성|스타|굿노트|노트인|노트풀|플렉슬|쉘프3|노션|추천 앱과 이유|
|---|---|---|---|---|---|---|---|---|---|
|종이 양식|[✅](https://www.samsung.com/us/support/answer/ANS10002888/)|[✅](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note)|[✅](https://apps.apple.com/us/app/goodnotes-6-ai-notes-docs/id1444383602)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|[✅](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)|[✅](https://play.google.com/store/apps/details?gl=US&hl=en_US&id=com.flexcil.flexcilnote)|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|?|노트쉘프3 — 코넬식 학습지 등 100종 이상|
|무한 캔버스|?|[✅](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note)|[✅](https://apps.apple.com/us/app/goodnotes-6-ai-notes-docs/id1444383602)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|?|?|?|?|노트인 — 정해진 종이와 무한 공간 중 선택|
|PDF 위에 필기|[✅](https://www.samsung.com/us/support/answer/ANS10002404/)|[✅](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note)|[✅](https://support.goodnotes.com/hc/en-us/articles/7353717816463-Import-files-into-Goodnotes)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|[✅](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)|[✅](https://play.google.com/store/apps/details?gl=US&hl=en_US&id=com.flexcil.flexcilnote)|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|?|플렉슬 — 인용한 내용에서 교재로 복귀|
|PDF 페이지 추가·재배치·합치기|?|?|?|?|?|[✅](https://play.google.com/store/apps/details?gl=US&hl=en_US&id=com.flexcil.flexcilnote)|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|?|플렉슬 — 순서 변경과 문서 합치기|

### 정리

|기능|삼성|스타|굿노트|노트인|노트풀|플렉슬|쉘프3|노션|추천 앱과 이유|
|---|---|---|---|---|---|---|---|---|---|
|폴더·노트 그룹|[✅](https://www.samsung.com/us/support/answer/ANS10004548/)|?|[✅](https://support.goodnotes.com/hc/en-us/articles/7353743594127-How-to-Search-Your-Notes)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|?|?|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|?|삼성노트 — 하위 폴더로 과목을 세분화|
|태그·라벨|[✅](https://www.samsung.com/ae/support/mobile-devices/tags-menu-in-the-samsung-notes-app-on-one-ui-7/)|?|?|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|[✅](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)|?|?|[✅](https://www.notion.com/help/database-properties)|노트풀 — 페이지에 계층형 태그 지정|
|본문 검색|?|?|[✅](https://support.goodnotes.com/hc/en-us/articles/7353743594127-How-to-Search-Your-Notes)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|?|[✅](https://support.flexcil.com/hc/en-us/articles/8155027675545-Search-text-in-the-document)|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|[✅](https://www.notion.com/help/search)|노트쉘프3 — 손글씨·타자·PDF 통합 검색|
|문서 안팎의 위치 연결|?|?|[✅](https://support.goodnotes.com/hc/en-us/articles/7353743248143-Create-external-and-internal-links)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|?|[✅](https://play.google.com/store/apps/details?gl=US&hl=en_US&id=com.flexcil.flexcilnote)|?|[✅](https://www.notion.com/help/create-links-and-backlinks)|플렉슬 — 발췌할 때 출처 자동 연결|

### 손글씨 인식·OCR

|기능|삼성|스타|굿노트|노트인|노트풀|플렉슬|쉘프3|노션|추천 앱과 이유|
|---|---|---|---|---|---|---|---|---|---|
|손글씨 검색|?|?|[✅](https://apps.apple.com/us/app/goodnotes-6-ai-notes-docs/id1444383602)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|?|?|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|?|굿노트 — 여러 공책에서 단어 검색|
|손글씨를 편집할 글자로 변환|[✅](https://www.samsung.com/us/support/answer/ANS10002404/)|?|[✅](https://support.goodnotes.com/hc/en-us/articles/7353695997199-Convert-handwriting-to-text)|[✅](https://play.google.com/store/apps/details?gl=gb&hl=en&id=com.orion.notein.global)|[✅](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)|?|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|?|노트인 — 필요한 부분만 올가미로 변환|
|사진 속 글자 추출|?|?|?|[✅](https://play.google.com/store/apps/details?gl=CN&hl=sk&id=com.orion.notein.global)|?|?|?|?|노트인 — 이미지 인식과 번역을 함께 안내|
|가져온 PDF에 새 OCR 글자층 추가|?|?|[·](https://support.goodnotes.com/hc/en-us/articles/7353743594127-How-to-Search-Your-Notes)|?|?|?|?|?|선정 보류 — 지원을 확인한 앱이 없음|

### 녹음·미디어

|기능|삼성|스타|굿노트|노트인|노트풀|플렉슬|쉘프3|노션|추천 앱과 이유|
|---|---|---|---|---|---|---|---|---|---|
|녹음하며 필기|[✅](https://www.samsung.com/us/support/answer/ANS10002888/)|[✅](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note)|[✅](https://apps.apple.com/us/app/goodnotes-6-ai-notes-docs/id1444383602)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|[✅](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)|[✅](https://play.google.com/store/apps/details?gl=US&hl=en_US&id=com.flexcil.flexcilnote)|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|?|노트인 — 속도를 바꾸고 구간 반복|
|필기 시점으로 녹음 이동|?|?|[✅](https://apps.apple.com/us/app/goodnotes-6-ai-notes-docs/id1444383602)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|[✅](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)|[✅](https://play.google.com/store/apps/details?gl=US&hl=en_US&id=com.flexcil.flexcilnote)|?|?|플렉슬 — 쓴 곳을 눌러 당시 설명 재생|
|이미지 넣기|?|[✅](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note)|[✅](https://apps.apple.com/us/app/goodnotes-6-ai-notes-docs/id1444383602)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|[✅](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)|[✅](https://play.google.com/store/apps/details?gl=US&hl=en_US&id=com.flexcil.flexcilnote)|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|?|플렉슬 — 다른 앱에서 끌어다 놓기|

### 공부

|기능|삼성|스타|굿노트|노트인|노트풀|플렉슬|쉘프3|노션|추천 앱과 이유|
|---|---|---|---|---|---|---|---|---|---|
|답 가리기|?|?|?|?|?|[✅](https://support.flexcil.com/hc/en-us/articles/22731018531225-Memorize-efficiently-with-the-masking-pen-function)|?|?|플렉슬 — 가림 표시만 골라 지울 수 있음|
|암기 카드와 간격 복습|?|?|[✅](https://support.goodnotes.com/hc/en-us/articles/7353742985487-Study-with-Smart-Learn)|?|?|?|?|?|굿노트 — 어려운 카드를 더 자주 제시|
|자료로 연습문제 생성|?|?|?|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|?|?|?|?|노트인 — 손글씨 답안과 해설 확인|

### 동기화·백업·내보내기

|기능|삼성|스타|굿노트|노트인|노트풀|플렉슬|쉘프3|노션|추천 앱과 이유|
|---|---|---|---|---|---|---|---|---|---|
|기기 간 동기화|[✅](https://www.samsung.com/us/support/answer/ANS10002888/)|?|[✅](https://apps.apple.com/us/app/goodnotes-6-ai-notes-docs/id1444383602)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|[✅](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)|[✅](https://support.flexcil.com/hc/en-us/articles/22708916439321-How-to-use-Cloud-Sync-feature)|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|?|노트인 — Drive와 OneDrive 중 선택|
|백업 사본 만들기|[✅](https://www.samsung.com/us/support/answer/ANS10001384/)|?|[✅](https://apps.apple.com/us/app/goodnotes-6-ai-notes-docs/id1444383602)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|?|[✅](https://support.flexcil.com/hc/en-us/articles/6857130951321-How-to-backup-and-restore-your-data)|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|[✅](https://www.notion.com/help/back-up-your-data)|플렉슬 — 전용 파일로 복원 절차 안내|
|PDF 내보내기|[✅](https://www.samsung.com/us/support/answer/ANS10002404/)|[✅](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note)|[✅](https://apps.apple.com/us/app/goodnotes-6-ai-notes-docs/id1444383602)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|[✅](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)|[✅](https://support.flexcil.com/hc/en-us/articles/10486592347545-Export-document-s)|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|[✅](https://www.notion.com/help/back-up-your-data)|플렉슬 — 다른 편집기에서 고칠 PDF 선택 가능|

### AI 기능

|기능|삼성|스타|굿노트|노트인|노트풀|플렉슬|쉘프3|노션|추천 앱과 이유|
|---|---|---|---|---|---|---|---|---|---|
|노트·문서 요약|[✅](https://www.samsung.com/us/support/answer/ANS10000941/)|?|[✅](https://apps.apple.com/us/app/goodnotes-6-ai-notes-docs/id1444383602)|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|?|?|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|?|노트인 — 요약에서 근거 페이지 확인|
|음성·회의 요약|?|[✅](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note)|[✅](https://apps.apple.com/us/app/goodnotes-6-ai-notes-docs/id1444383602)|?|?|?|?|[✅](https://www.notion.com/help/how-to-use-notion-notetaker)|노션 — 직접 적은 메모도 요약에 반영|
|자료 설명·풀이|?|?|?|[✅](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)|?|?|[✅](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)|?|노트인 — 문제에 동그라미를 치고 추가 질문|

### 노션식 블록·데이터베이스

|기능|삼성|스타|굿노트|노트인|노트풀|플렉슬|쉘프3|노션|추천 앱과 이유|
|---|---|---|---|---|---|---|---|---|---|
|문단 단위 이동·종류 변경|?|?|?|?|?|?|?|[✅](https://www.notion.com/en-gb/help/writing-and-editing-basics)|노션 — 글머리표를 체크박스로 변환|
|항목별 속성 관리|?|?|?|?|?|?|?|[✅](https://www.notion.com/help/database-properties)|노션 — 태그와 담당자 등 지정|
|같은 목록을 표·보드·달력으로 보기|?|?|?|?|?|?|?|[✅](https://www.notion.com/en-gb/help/guides/using-database-views)|노션 — 중복 입력 없이 관점 전환|

[굿노트 검색 안내](https://support.goodnotes.com/hc/en-us/articles/7353743594127-How-to-Search-Your-Notes)는 이미 글자 정보가 있는 PDF를 검색할 수 있지만 가져온 PDF에 OCR을 새로 적용하지 않는다고 설명한다. [노트인의 이미지 인식](https://play.google.com/store/apps/details?gl=CN&hl=sk&id=com.orion.notein.global)도 PDF에 검색용 글자층을 저장한다는 근거는 아니다. [노트쉘프의 S펜 지우개](https://noteshelf-support.fluidtouch.biz/hc/en-us/articles/360046263774-Using-the-Samsung-Galaxy-S-Pen-in-Noteshelf-for-Android)는 Android 공통 안내로, 3에서 버튼 동작은 실기기 확인이 필요하다. [삼성 도형 보정](https://community.samsung.com/us/conversations/global-content/Dec-25-Samsung-Notes-Updated-Features-Improvements-and-Tips/us_3457468?commentId=us_3467379)은 삼성 커뮤니티의 업데이트 안내를 참고했다.

## 앱마다 특히 돋보인 장점 세 가지

같은 기능을 쓸 때 어떤 수고를 덜어 주는지 비교했다. 각 번호의 링크는 기능 근거이며, 활용 효과는 조사자의 판단이다.

| 앱 | ① | ② | ③ |
|---|---|---|---|
| 삼성노트 | [S펜 안내선과 정렬](https://www.samsung.com/us/support/answer/ANS10002888/)로 줄이 기울어지는 문제를 줄인다 | [영역 지우개 크기](https://www.samsung.com/us/support/answer/ANS10002888/)를 조절해 좁은 수식도 고친다 | [Word·PowerPoint 저장](https://www.samsung.com/us/support/answer/ANS10001384/)으로 문서와 발표 자료에 다시 쓴다 |
| 스타노트 | [무한 캔버스와 레이어](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note)가 있어 큰 개념도를 단계별로 그리기 좋다 | [녹음 요약을 필기와 함께 관리](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note)해 다시 들을 부분을 고르기 쉽다 | [Pro 일회 구매](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note)로 매달 구독할 부담이 작다 |
| 굿노트 | [난도별 복습 간격](https://support.goodnotes.com/hc/en-us/articles/7353742985487-Study-with-Smart-Learn)으로 외운 카드에 쓰는 시간을 줄인다 | [PDF 목차 자동 반영과 직접 작성](https://apps.apple.com/us/app/goodnotes-6-ai-notes-docs/id1444383602)으로 긴 책을 찾아보기 좋다 | [손글씨와 녹음 시점 연결](https://apps.apple.com/us/app/goodnotes-6-ai-notes-docs/id1444383602)로 강의 중 빠진 말을 찾는다 |
| 노트인 | [양방향 링크](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)로 풀이와 개념 노트를 오간다 | [구간 반복과 배속](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)으로 어려운 설명만 다시 듣는다 | [원문 쪽수가 연결된 AI 목차](https://play.google.com/store/apps/details?gl=IN&id=com.orion.notein.global)로 긴 강의 자료를 나눈다 |
| 노트풀 | [상위·하위 태그](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)로 노트와 페이지를 함께 분류한다 | [층 숨김과 순서 변경](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)으로 문제 위의 풀이만 감춘다 | [한 공책 안에 여러 종이 양식](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334)을 섞어 줄글과 그래프를 번갈아 쓴다 |
| 플렉슬 | [발췌 출처 자동 연결](https://play.google.com/store/apps/details?gl=US&hl=en_US&id=com.flexcil.flexcilnote)로 페이지 번호를 따로 적지 않는다 | [펜 동작으로 글·그림 캡처](https://play.google.com/store/apps/details?gl=US&hl=en_US&id=com.flexcil.flexcilnote)가 가능해 교재 정리가 빠르다 | [가림 표시 전용 지우기](https://support.flexcil.com/hc/en-us/articles/22731018531225-Memorize-efficiently-with-the-masking-pen-function)로 밑줄을 보존하며 복습한다 |
| 노트쉘프3 | [다양한 학습·계획 양식](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)으로 빈 페이지부터 꾸밀 일을 줄인다 | [PDF에 빈 페이지 추가](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)로 풀이 공간을 확보한다 | [손글씨·타자·PDF 검색](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3)으로 어디에 적었는지 몰라도 찾기 좋다 |
| 노션 | [블록 종류 변경](https://www.notion.com/en-gb/help/writing-and-editing-basics)으로 회의 메모를 할 일로 바꾼다 | [역링크](https://www.notion.com/help/create-links-and-backlinks)로 현재 페이지를 인용한 다른 글을 찾는다 | [한 목록의 여러 보기](https://www.notion.com/en-gb/help/guides/using-database-views)로 같은 과제를 일정과 진행 단계별로 살핀다 |

## 우리 앱에 권하는 순서

아래는 [개인용·기기 안 저장 원칙](../../AGENTS.md)에 맞춘 기능 제안이다. 다른 앱의 화면이나 아이콘은 따라 하지 않는다.

| 우선순위 | 기능과 이유 |
|---|---|
| 꼭 넣을 기능 | [펜과 부분 지우개](https://www.samsung.com/us/support/answer/ANS10002888/), [올가미](https://www.samsung.com/us/support/answer/ANS10003634/), [도형](https://support.goodnotes.com/hc/en-us/articles/13682939148943-Draw-shapes-and-build-diagrams-in-Goodnotes), 실행 취소를 한 묶음으로 제공한다. 태블릿에서는 오래 써도 수정이 쉽고 휴대폰에서는 확대해서 작은 부분을 고칠 수 있어야 한다. |
| 꼭 넣을 기능 | [기본 종이와 PDF 필기](https://play.google.com/store/apps/details?hl=en&id=com.fluidtouch.noteshelf3), [폴더](https://www.samsung.com/us/support/answer/ANS10004548/), [태그](https://www.samsung.com/ae/support/mobile-devices/tags-menu-in-the-samsung-notes-app-on-one-ui-7/), [본문 검색](https://support.flexcil.com/hc/en-us/articles/8155027675545-Search-text-in-the-document)을 넣는다. 교재와 필기를 한곳에서 찾는 데 필요한 최소 구성이다. |
| 꼭 넣을 기능 | [복원용 백업](https://support.flexcil.com/hc/en-us/articles/6857130951321-How-to-backup-and-restore-your-data)과 [열람용 PDF](https://support.flexcil.com/hc/en-us/articles/10486592347545-Export-document-s)를 구분한다. 백업에는 원본·필기·링크·인식 결과를 담고 다른 기기에서 복원할 때 기존 노트를 덮어쓰기 전에 확인한다. |
| 있으면 좋은 기능 | [층 숨김](https://apps.apple.com/si/app/noteful-notes-pdf-markup/id1587904334), [답 가리기](https://support.flexcil.com/hc/en-us/articles/22731018531225-Memorize-efficiently-with-the-masking-pen-function), [간격 복습](https://support.goodnotes.com/hc/en-us/articles/7353742985487-Study-with-Smart-Learn) 순으로 늘린다. 직접 가리기부터 시작하면 자동 문제 생성 없이도 복습할 수 있다. |
| 있으면 좋은 기능 | [무한 캔버스](https://play.google.com/store/apps/details?id=com.onyx.galaxy.global.note), [녹음 시점 연결](https://play.google.com/store/apps/details?gl=US&hl=en_US&id=com.flexcil.flexcilnote), [체크박스 블록](https://www.notion.com/en-gb/help/writing-and-editing-basics)을 선택 기능으로 둔다. 큰 그림과 긴 녹음은 먼저 저장 공간과 휴대폰 성능을 확인한다. |
| 빼도 되는 기능 | [실시간 공동 편집](https://apps.apple.com/us/app/goodnotes-6-ai-notes-docs/id1444383602)과 [클라우드 자동 동기화](https://support.flexcil.com/hc/en-us/articles/22708916439321-How-to-use-Cloud-Sync-feature)는 여러 사람이 동시에 고친 내용을 맞추거나 외부에 사본을 두는 문제가 있다. 개인용 첫 버전은 직접 백업·복원으로 충분하다. |
| 빼도 되는 기능 | [담당자 배정](https://www.notion.com/help/database-properties)과 [여러 데이터베이스 보기](https://www.notion.com/en-gb/help/guides/using-database-views)는 혼자 교재를 읽는 목적에서 우선순위가 낮다. 외부 전송이 필요한 AI 요약도 제외한다. [참고 앱의 요약 기능](https://www.samsung.com/us/support/answer/ANS10000941/)이 모두 서버 방식이라는 뜻은 아니다. |

### 이미 있는 OCR과 연결할 기능

[현재 스캔·PDF 글자층 기능](../STATUS.md)을 다음 순서로 활용하길 권한다.

1. **먼저 검색부터** — [PDF 본문 검색](https://support.flexcil.com/hc/en-us/articles/8155027675545-Search-text-in-the-document)처럼 인식된 단어를 찾으면 노트 이름과 쪽수를 보여 주고 그 페이지를 연다. 단어 위치까지 저장할 수 있으면 해당 부분도 강조한다.
2. **필기한 뒤에도 검색 유지** — [주석 내보내기](https://support.flexcil.com/hc/en-us/articles/10486592347545-Export-document-s)를 참고해 원본과 필기를 따로 보관한다. PDF로 내보낸 뒤에도 원래 인식한 문장을 다른 뷰어에서 검색하고 복사할 수 있는지 확인한다.
3. **발췌에서 복습까지** — [출처 자동 연결](https://play.google.com/store/apps/details?gl=US&hl=en_US&id=com.flexcil.flexcilnote)과 [암기 카드](https://support.goodnotes.com/hc/en-us/articles/7353742985487-Study-with-Smart-Learn)를 묶는다. 선택한 인식 문장을 고친 다음 카드 뒷면에 넣고, 카드를 누르면 원본 쪽을 열게 한다.

**실기기 확인 필요** — [손글씨 변환](https://support.goodnotes.com/hc/en-us/articles/7353695997199-Convert-handwriting-to-text)은 기존 인쇄물 OCR만으로 충분한지 미확인이다. 한글 흘림체와 수식이 섞인 페이지로 따로 시험한다. 휴대폰과 태블릿에서는 S펜으로 쓸 때 손바닥이 선을 남기는지, 큰 PDF에서 검색한 위치가 맞는지, 백업을 옮긴 뒤 필기와 출처 링크가 살아 있는지도 확인한다.
