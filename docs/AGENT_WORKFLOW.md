# 에이전트 작업 흐름 (Claude · Codex · Gemini)

누가 어떤 역할이고 누가 대타인지는 `docs/ROLES.md` 표가 정한다. 자동 실행도 그 표를 읽는다.

## 가장 쉬운 방법: 이슈를 쓰기만 한다
1. 휴대폰 GitHub 앱에서 새 이슈를 쓴다. 대충 써도 된다. 라벨은 필요 없다.
   - 예: "사진 찍은 거 한글파일로도 저장되게 해줘" / "굿노트 필기 인식은 어떻게 하는 거야?"
2. 접수 담당(Gemini)이 자동으로 읽고 종류를 정한다.
   - **질문**이면: 이슈에 댓글로 답만 하고 끝난다(코드 수정·PR 없음)
   - **코딩·조사·검수**면: 작업 카드로 바꿔 "이렇게 이해했어요"를 달고, `docs/ROLES.md`의 담당이 자동으로 일해 PR을 연다. 담당이 한도 초과·연결 안 됨이면 대타가 이어받는다
3. 해석이 틀렸으면 `/요청 아니고 …` 댓글. 접수 담당이 질문하면 `/요청 답변` 댓글로 답한다.

자동 접수를 건너뛰는 이슈: 제목이 `[메모]`로 시작, 처음부터 라벨을 붙여 만든 이슈, 본문에 `종류:` 줄이 있는 정식 작업 카드(총괄이 만든 것). 이미 있는 이슈를 접수시키려면 `요청` 라벨을 붙이거나 `/요청` 댓글.

자동으로 진행하지 않고 멈추는 경우(`대기` 라벨): 접수 담당이 확인이 필요하다고 본 요청(해석이 여러 가지, 디자인 변경, 기능 삭제, 외부 서버 전송, 저장 구조 변경), 종류가 총괄인 요청, 담당·대타 모두 한도 초과. 총괄 일은 Claude 대화에서 "이슈 #N 봐줘"라고 한다.

## 담당을 직접 정하기
| 하고 싶은 일 | 방법 |
|---|---|
| 특정 담당에게 새 작업 | 이슈에 `codex` · `gemini` · `claude` 라벨 (작업 카드 맨 위에 `종류: 코딩` 등) |
| 이슈·PR에 이어서 요청 | `/codex 요청` · `/gemini 요청` · `/claude 요청` 댓글 |
| Codex 코드 리뷰 | PR에 `@codex review` 댓글 (ChatGPT 쪽 기능) |

직접 정해도 그 담당이 안 되면 표의 대타 순서로 넘어간다. 라벨은 한 번에 하나만 붙인다(두 개를 같이 붙이면 둘 다 돈다).
라벨·`/` 댓글은 저장소 소유자 계정이 단 것에만 반응한다. **머지는 자동으로 하지 않는다.**

## 상위 모드 (소유자 결정 2026-12-20)
같은 이슈·PR에서 에이전트 작업이 **두 번 이상 실패**하면 다음 실행은 상위 모드로 돈다: Codex는 더 깊이 생각하는 설정(`model_reasoning_effort=high`), Claude는 상위 모델(`opus`). 실패 원인을 먼저 읽고 다른 방법을 찾으라고 지시한다. 요청에 `[상위]`를 쓰면 바로 상위 모드로 돈다. 예: `/codex [상위] 이 버그 고쳐줘`

## 스킬(반복해서 필요한 전문 지식)
반복해서 필요한 지식·절차는 `skills/<이름>/SKILL.md`에 적는다(예: HWPX 구조, 작업 카드 쓰는 법). 어느 에이전트든 작업 카드가 가리키거나 작업과 관련된 스킬 문서를 먼저 읽는다. 총괄이 필요를 보고 만들고 고친다. 소유자가 고를 필요는 없다.

## 결과 확인과 머지
- 에이전트가 `task/issue-N-<담당>` 브랜치로 PR을 열고 CI를 돌린다. 대타가 만든 PR은 제목에 `[대타 …]`, 라벨 `대타`.
- 검수 담당이 리뷰한다. Claude 대화에서 "PR #N 봐줘"라고 하면 된다.
- PR에 `ci` 라벨을 붙이면 CI가 다시 돈다. 통과 + 리뷰 문제 없음 → 머지. main 머지 시 `latest` 릴리스에 APK가 올라간다.

## 파일 구조
- `.github/workflows/agent.yml`: 입구. 새 이슈·라벨·댓글을 받아 접수 → 담당 배정 → 대타 순서로 실행
- `.github/workflows/agent-run.yml`: 공통 실행기. Codex·Gemini·Claude CLI를 돌리고 한도 초과·연결 안 됨을 알아본다
- `tools/agent_plan.py`: `docs/ROLES.md` 표에서 담당·대타 순서를 읽는다 (테스트: `cd tools && python3 -m unittest test_agent_plan`)
- `.github/workflows/codex-auth.yml`: Codex 로그인 유지(3일마다)

## 준비 (한 번만)
### Codex — 완료 (2026-12-20)
ChatGPT 구독 로그인. 풀리면 Actions > `Codex 로그인 유지` > Run workflow (mode=login) → 로그의 코드를 https://auth.openai.com/codex/device 에 15분 안에 입력.

### Gemini — 완료 (2026-12-20)
Google AI Studio 무료 키를 Secret `GEMINI_API_KEY`에 등록했다. AI Studio에 결제 수단을 등록하지 않으면 무료 한도를 넘어도 요금 없이 실패만 한다.
무료 등급은 입력 내용이 Google 서비스 개선에 쓰일 수 있으므로 저장소에 개인 자료를 넣지 않는다.

### Claude — 토큰 등록 필요
Claude 구독(Pro/Max) 토큰을 Secret `CLAUDE_CODE_OAUTH_TOKEN`에 등록한다. 비용은 Claude 구독 한도에서 나간다.
1. 컴퓨터(Windows·Mac)에서 한 번만: Node.js 설치 후 터미널에서 `npm install -g @anthropic-ai/claude-code`
2. `claude setup-token` 실행 → 열리는 브라우저에서 Claude 계정으로 로그인 → 터미널에 긴 토큰이 나온다
3. https://github.com/aijpk1007-beep/ocr-and-note/settings/secrets/actions/new 에서 이름 `CLAUDE_CODE_OAUTH_TOKEN`, 값에 토큰을 붙여 넣는다. 토큰은 채팅이나 파일에 붙여 넣지 않는다
토큰이 없는 동안 Claude 차례가 오면 "로그인·키 없음"으로 보고 다음 대타로 넘어가거나 `대기`로 멈춘다.

## 주의
- 한도 숫자는 회사들이 수시로 바꾼다. "한도 초과" 판단은 오류 문구(usage limit, quota, 429 등)로 한다. 놓치는 문구가 생기면 `agent-run.yml`의 `limit=` 줄에 더한다.
- GitHub Actions 실행 시간(비공개 저장소 월 2,000분 무료)을 CI와 모든 에이전트가 함께 쓴다.
- 이 흐름의 첫 설계는 gongmu-hub `docs/CODEX_WORKFLOW.md`다.
