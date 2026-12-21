# 종이 공책 저장 구조

앱 내부 notes.db의 [버전 1](../app/schemas/kr.ocrnote.data.NoteDatabase/1.json)을 [버전 2](../app/schemas/kr.ocrnote.data.NoteDatabase/2.json)를 거쳐 [버전 3](../app/schemas/kr.ocrnote.data.NoteDatabase/3.json)으로 이전한 뒤 [버전 4](../app/schemas/kr.ocrnote.data.NoteDatabase/4.json)에서 획을 추가한다. [버전 5](../app/schemas/kr.ocrnote.data.NoteDatabase/5.json)에서 글자 배율을 추가한다.

```
Folder (id, name, color, position, createdAt)
Note (id, title, createdAt, updatedAt, cover, paper, folderId?)
 └─ Page (id, noteId, position, paper, width, height, pdfId?, pdfPage?, outline?, bookmark?)
     └─ Layer (id, pageId, position, name, visible)
         ├─ Element (id, layerId, z, type, x, y, w, h, text, imagePath, textScale)
         └─ Stroke (id, layerId, z, tool, color, width, points, createdAt)
```

- 기본 키는 UUID 문자열이다. 쪽·층·요소·획은 바로 위 부모를 참조하며 부모 삭제 시 함께 삭제된다.
- 표지 키 기본값은 plain이다. 새 쪽은 공책의 기본 속지(BLANK, LINED, GRID, DOT 중 하나)를 복사한다. 기본 크기는 A4 세로 595×842pt다. 쪽과 층의 position은 0부터 시작한다.
- 새 쪽에는 보이는 기본 층 하나를 만든다. position이 큰 층이 앞에 온다. 층 안에서 요소와 획이 z를 공유한다. 왼쪽 위를 원점으로 위치와 크기를 pt로 기록한다.
- 최근은 updatedAt(Unix 밀리초) 내림차순으로 10개까지 표시한다. 서재는 본문이나 그림을 읽지 않고 Note와 Folder만 조회한다.
- 2→3 이전은 Folder와 Note.folderId 및 색인을 추가한다. 기존 공책은 폴더 미지정(null)이며 폴더 삭제 시 참조만 null로 바뀐다. 폴더는 한 단계다.
- 첫 쪽은 A4(595×842), ISO B5(499×709), 편지(612×792) 중 하나이며 가로는 폭과 높이를 맞바꾼다. 추가 쪽은 첫 쪽 크기를 따른다. 마지막 표지·속지·크기·방향은 기기 내 SharedPreferences의 book_defaults에 기록한다. 제목은 비워 두면 빈 문자열로 저장하고 화면에서는 제목 없음으로 표시한다.

## 벡터 필기와 층

- 3→4 이전은 Stroke 테이블과 (layerId, z) 색인만 추가한다. 층을 지우면 그 층의 요소와 획도 삭제된다. 아래 층과 합칠 때는 요소와 획의 layerId를 아래 층으로 바꾸고 아래 층의 마지막 z 뒤에 이어 붙인다.
- tool은 PEN, HIGHLIGHTER 또는 SHAPE, color는 ARGB 정수, width는 기준 굵기(pt), createdAt은 Unix 밀리초다. 부분 지우기로 나뉜 획은 새 ID를 받고 원래 z와 도구 설정을 유지한다.
- points는 core의 encodeInk와 decodeInk로 변환하는 BLOB이다. zlib으로 압축하기 전에는 빅 엔디언으로 형식 버전 1과 필압 감도(각 1바이트), 점 수(Int32), 점마다 보정한 쪽 x·y(pt)와 압력(각 Float32), 직전 점과의 시간 차(ms, Int32)를 쓴다. 첫 점의 시간 차는 0이다. 다시 열 때 손떨림 보정을 반복하지 않는다.
- 필기만 바뀌면 변경한 획만 한 트랜잭션에서 저장한다. 그리기용 경로와 공책별 최근 50단계 실행 취소·다시 실행 기록은 메모리에만 둔다. 현재 층은 쪽별 편집 상태이며 다시 열면 맨 앞 층부터 시작한다. 앱 내부 SharedPreferences의 ink에 펜 설정·최근 색·즐겨찾기·지우개 설정·손가락 쓰기를 저장한다.

## 올가미와 도형

- 4→5 이전에서 Element에 textScale(REAL, 기본 1.0)을 추가한다. 기존 글상자의 글자 크기와 줄 높이는 각각 20pt, 28pt로 유지한다. 올가미로 확대·축소할 때 글상자 크기와 textScale에 같은 배율을 적용한다. 그림은 위치·크기만 바뀐다.
- 도형과 보정한 손그림은 SHAPE 획으로 기록한다. 점 목록은 직선, 화살촉을 포함한 선, 닫힌 다각형 또는 타원의 둘레다. 점의 필압 감도는 0이다. 획의 이동과 크기 변경은 각 점의 좌표를 바꾸며 확대·축소 시 굵기도 함께 바꾼다.
- 복사한 항목은 앱 메모리에 둔다. 붙여넣을 때 새 ID를 발급하고 현재 층의 맨 위에 기존 겹침 순서대로 넣는다. 잘라내기나 삭제 후 마지막 그림 참조가 사라지면 실행 취소 기록이나 복사본에 필요한 원본을 앱 캐시에 임시 보관한다. 다시 저장할 때 원본 위치로 복원하며 편집 모델이 종료되면 남은 임시 사본을 정리한다.
- 펜의 손그림 보정 설정은 ink의 straighten 키에 저장한다. 내보내기와 인쇄는 공책 자료를 바꾸지 않는다.

## 이전과 저장

기존 공책의 제목과 시각을 유지한다. 빈 공책에도 한 쪽과 기본 층을 둔다. NoteBlock을 position 순으로 읽고 48pt 안쪽에 16pt 간격으로 쌓는다. 글은 전각 20pt와 줄 높이 28pt로 추정한다. 긴 글은 문단을 우선하고 한 문단이 너무 길면 줄 단위로 나눈다. 줄바꿈은 원문에 남긴다. 그림은 파일의 크기와 회전 정보를 읽어 비율을 유지하며 안쪽에 맞춘다. 크기를 알 수 없으면 4대 3으로 본다. 남은 공간이 부족하면 새 쪽에 놓는다. 모든 공책을 옮긴 뒤 이전 테이블을 삭제한다.

사진 원본과 가져온 영역은 앱 내부 note-images 아래에 둔다. 이전과 요소 복사 때는 경로만 재사용한다. 저장은 한 트랜잭션에서 처리하고 마지막 참조가 사라진 파일만 성공 후 삭제한다. 빈 문자열인 글상자는 저장하지 않는다. 긴 글에서 분리된 공백과 줄바꿈은 유지한다. 화면을 떠날 때 제목과 모든 층의 요소·획이 모두 비면 공책을 삭제한다.

## 교재 PDF • [Room 6](../app/schemas/kr.ocrnote.data.NoteDatabase/6.json)

5→6 이전은 Page에 nullable 열 네 개를 추가한다. 기존 쪽은 모두 null이다. pdfId는 원본의 SHA-256(소문자 64자리), pdfPage는 0부터 센 원본 쪽 번호다. width·height는 CropBox에 회전을 적용한 pt 크기다. outline은 이 쪽으로 연결되는 원본 목차 제목을 줄바꿈으로 구분해 보관한다. bookmark는 사용자가 이 공책의 쪽에 붙인 이름이다.

원본은 내부 저장소의 `pdfs/<pdfId>.pdf`에 한 번 보관한다. 마지막 참조가 사라지면 원본과 같은 ID의 글자 캐시 디렉터리를 삭제한다.

- `pdfs/<pdfId>/<pdfPage>.boxes`가 없으면 추출 전, 0바이트면 글자 없음이다. 임시 파일을 다 쓴 뒤 이름을 바꾼다.
- DataOutputStream 순서는 글자 수와 글자 상자들, 줄 수와 각 줄의 데이터다. 각 줄은 줄 상자, 단어 수, 단어 상자들로 구성한다. 개수는 Int다.
- 상자는 UTF-8 바이트 길이(Int), UTF-8 글자, 왼쪽·위·오른쪽·아래(Float) 순이다. 원점은 회전된 쪽의 왼쪽 위이며 단위는 pt다.

## 교재 묶음과 연결 • [Room 7](../app/schemas/kr.ocrnote.data.NoteDatabase/7.json)

6→7 이전은 두 테이블과 공책별 조회용 인덱스를 만들고 Element에 nullable 열 9개를 추가한다. 기존 요소의 연결 열은 모두 null이다. 기존 공책·쪽·층·필기와 PDF 파일 및 경로는 그대로 둔다.

- StudyBundle(bookId, createdAt)의 기본 키는 교재 Note.id다. 교재 한 권에 묶음 하나를 두고 교재 제목을 공유한다.
- Member(bookId, noteId, color, position)는 묶음과 공책의 ID 쌍을 기본 키로 쓴다. color는 ARGB 정수이고 position은 탭 순서다. 교재나 공책을 삭제하면 해당 소속도 삭제한다. 묶음에서 빼기는 소속만 지워 공책 내용과 기존 원문 링크를 유지한다.
- Element 하나에 SourceLink 하나를 선택적으로 저장한다. 연결 ID는 Element.id이며 대상 공책과 쪽은 Layer와 Page로 찾는다. 링크만 넣은 경우에는 빈 TEXT 요소도 저장한다. 요소를 지우거나 실행 취소하면 연결도 함께 삭제·복원한다.
- src_bookId와 src_pageId는 교재와 쪽 ID다. src_number는 연결 당시 1부터 센 쪽 번호다. 쪽 삽입 뒤에도 원래 쪽 ID를 따라간다. 전체 저장 시 쪽을 다시 쓰므로 원문 쪽에는 삭제 연쇄를 걸지 않는다.
- src_left, src_top, src_right, src_bottom은 회전 적용 후 왼쪽 위를 원점으로 너비·높이 각각에 대해 0~1로 정규화한 영역이다. src_label은 수정할 수 있는 칩 이름이고 src_createdAt은 생성 시각(Unix 밀리초)이다.

## 강의 녹음 • [Room 11](../app/schemas/kr.ocrnote.data.NoteDatabase/11.json)
- `Recording(id, noteId, startedAt, durationMs)` 표 추가. 공책을 지우면 함께 지워진다. 파일은 `filesDir/recordings/<id>.m4a`(AAC)이고 기기 밖으로 보내지 않는다.
- `Stroke`·`Element`에 `recordingId`(없으면 null)와 `recordingMs`(녹음 시작부터 ms)를 더했다. 외래 키는 걸지 않는다(쪽 저장 때 획을 지우고 다시 넣기 때문). 녹음을 지우면 `recordingId`만 null로 돌리고 필기는 남긴다.
- 백업 형식 3부터 `Recording` 행과 녹음 파일을 담는다. 형식 1·2 백업은 시점 없이 복원된다.
