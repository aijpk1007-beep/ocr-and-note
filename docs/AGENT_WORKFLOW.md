# 에이전트 작업 흐름 (Claude · Codex · Gemini)

gongmu-hub의 `CODEX_WORKFLOW.md`를 바탕으로 Gemini를 더했다. 누가 어떤 역할인지는 `docs/ROLES.md`가 정한다.

## 흐름
1. **총괄**이 이슈에 작업 카드를 쓴다: `종류`, 목표, 바꿀 파일, 완료 조건, 테스트 방법.
2. 담당에 맞는 라벨을 붙인다: `codex` → Codex 작업(`codex-task.yml`), `gemini` → Gemini 작업(`gemini-task.yml`).
   Claude가 담당이면 라벨 없이 Claude Code 세션에서 바로 작업한다.
3. 워크플로가 `task/issue-N-<담당>` 브랜치에 커밋하고 PR을 연다(설정상 PR을 못 열면 이슈에 알리고 총괄이 연다).
4. **검수** 담당이 PR을 리뷰한다. 고칠 점은 PR에 `/codex <요청>` 또는 `/gemini <요청>` 댓글.
5. PR에 `ci` 라벨을 붙이면 CI(테스트·린트)가 돈다. 통과 + 리뷰 문제 없음 → 머지. main 머지 시 `latest` 릴리스에 APK가 올라간다.

라벨과 `/codex`·`/gemini` 댓글은 저장소 소유자 계정이 단 것에만 반응한다.

## Codex 준비 (gongmu-hub와 같음, 이 저장소에서 한 번 더 필요)
Actions 캐시는 저장소마다 따로라서 로그인을 이 저장소에서 다시 해야 한다.
1. ChatGPT 설정 > 보안 > Codex 기기 코드 인증 켜기(이미 켰으면 생략)
2. Actions > `Codex 로그인 유지` > Run workflow (mode=login)
3. 로그의 `Log in with device code` 단계 코드를 https://auth.openai.com/codex/device 에 15분 안에 입력
4. 이후 3일마다 자동 갱신

## Gemini 준비 (무료)
1. https://aistudio.google.com 에서 Google 계정으로 로그인 → **Get API key** → 키 만들기. **결제 수단은 등록하지 않는다**(그러면 무료 한도를 넘어도 요금이 나가지 않고 실패만 한다).
2. 이 저장소 Settings > Secrets and variables > Actions > New repository secret: 이름 `GEMINI_API_KEY`, 값에 키를 붙여 넣는다. (키를 채팅이나 파일에 붙여 넣지 않는다)
3. 이슈에 `gemini` 라벨을 붙여 시험한다.
4. (선택, 검수용) GitHub Marketplace의 **Gemini Code Assist** 앱을 이 저장소에 설치하면 PR 자동 요약·리뷰와 `/gemini review` 댓글을 무료로 쓸 수 있다. 위의 `/gemini <요청>`(우리 워크플로)과 이름이 겹치므로, 앱을 설치하면 리뷰 요청은 `/gemini review`로만 쓴다.

주의
- 무료 등급은 Google이 입력 내용을 서비스 개선에 쓸 수 있다. 이 저장소에는 개인 자료를 넣지 않는다(AGENTS.md 12·13).
- 무료 한도(분당·일일 요청 수)는 Google이 수시로 바꾼다. 한도에 걸리면 워크플로가 실패로 끝나고 이슈에 실패 댓글이 달린다. 다음 날 다시 시도.
- GitHub Actions 실행 시간은 비공개 저장소 무료 한도(월 2,000분)에서 Codex·Gemini·CI가 함께 쓴다.
