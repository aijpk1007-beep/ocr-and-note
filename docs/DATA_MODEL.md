# 종이 공책 저장 구조

앱 내부 notes.db의 [버전 1](../app/schemas/kr.ocrnote.data.NoteDatabase/1.json)을 [버전 2](../app/schemas/kr.ocrnote.data.NoteDatabase/2.json)로 이전한다.

```
Note (id, title, createdAt, updatedAt, cover, paper)
 └─ Page (id, noteId, position, paper, width, height)
     └─ Layer (id, pageId, position, name, visible)
         └─ Element (id, layerId, z, type, x, y, w, h, text, imagePath)
```

- 기본 키는 UUID 문자열이다. 각 자식은 바로 위 부모를 참조하며 부모 삭제 시 함께 삭제된다.
- 표지 키 기본값은 plain이다. 새 쪽은 공책의 기본 속지(BLANK, LINED, GRID, DOT 중 하나)를 복사한다. 기본 크기는 A4 세로 595×842pt다. 쪽과 층의 position은 0부터 시작한다.
- 지금은 쪽마다 보이는 기본 층 하나를 만든다. 나중에 필기 획은 층을 참조한다. 요소는 z가 클수록 앞에 그린다. 왼쪽 위를 원점으로 위치와 크기를 pt로 기록한다.
- 목록은 updatedAt(Unix 밀리초) 내림차순이다. 첫 쪽의 글 앞 60자와 첫 그림을 미리 본다.

## 이전과 저장

기존 공책의 제목과 시각을 유지한다. 빈 공책에도 한 쪽과 기본 층을 둔다. NoteBlock을 position 순으로 읽고 48pt 안쪽에 16pt 간격으로 쌓는다. 글은 전각 20pt와 줄 높이 28pt로 추정한다. 긴 글은 문단을 우선하고 한 문단이 너무 길면 줄 단위로 나눈다. 줄바꿈은 원문에 남긴다. 그림은 파일의 크기와 회전 정보를 읽어 비율을 유지하며 안쪽에 맞춘다. 크기를 알 수 없으면 4대 3으로 본다. 남은 공간이 부족하면 새 쪽에 놓는다. 모든 공책을 옮긴 뒤 이전 테이블을 삭제한다.

사진 원본과 가져온 영역은 앱 내부 note-images 아래에 둔다. 이전과 요소 복사 때는 경로만 재사용한다. 저장은 한 트랜잭션에서 처리하고 마지막 참조가 사라진 파일만 성공 후 삭제한다. 빈 문자열인 글상자는 저장하지 않는다. 긴 글에서 분리된 공백과 줄바꿈은 유지한다. 화면을 떠날 때 제목과 요소가 모두 비면 공책을 삭제한다.
