# 노트 저장 구조

Room 버전 1은 앱 내부의 `notes.db`를 사용한다. 최초 스키마는
[1.json](../app/schemas/kr.ocrnote.data.NoteDatabase/1.json)에 있다.
다음 변경부터는 이전 버전의 자료를 옮기는 마이그레이션과 테스트를 함께 추가한다.

## Note

| 열 | 의미 |
|---|---|
| id | 노트 UUID 문자열, 기본 키 |
| title | 제목. 빈 문자열이면 목록에서 첫 글 블록의 앞 60자를 사용 |
| createdAt | 만든 시각, Unix 밀리초 |
| updatedAt | 마지막 수정 시각, Unix 밀리초. 목록은 이 값의 내림차순 |

## NoteBlock

| 열 | 의미 |
|---|---|
| id | 블록 UUID 문자열, 기본 키 |
| noteId | Note.id 외래 키. 노트 삭제 시 함께 삭제 |
| position | 노트 안에서 0부터 시작하는 표시 순서 |
| type | 글은 TEXT, 그림은 IMAGE |
| text | 글 본문. 그림이면 빈 문자열 |
| imagePath | 그림은 filesDir 기준 상대 경로 `note-images/<UUID>`, 글은 NULL |

각 그림은 선택할 때마다 별도 파일로 복사한다. 저장할 때 공백뿐인 글 블록을
제외하고 순서를 다시 매긴 뒤 노트와 블록을 한 트랜잭션에서 갱신한다.
노트 또는 그림 블록을 지우면 트랜잭션 성공 후 해당 그림 파일을 삭제한다.
