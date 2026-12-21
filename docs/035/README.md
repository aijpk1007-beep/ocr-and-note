# 035 여러 쪽 서식 세트 — 화면 사진

> 037에서 색·선·글꼴·배치를 소유자 참고 사진 느낌으로 바꿔 사진을 다시 찍었다. 아래 "알게 된 것" 중 물빛 종이색·글꼴 항목은 옛 내용이다(이제 종이는 쪽 자체가 미색이고, 코넬 머리글은 고정폭·플래너 제목은 세리프 글꼴).

`ScreenPhotoTest`(`set*` 테스트 5개)가 Robolectric으로 찍었다. 모두 태블릿 세로(924 × 1480dp), 쪽 한 장이 화면에 다 보이게 했다(아래에 다음 쪽 머리가 조금 보인다). 사진은 실기기가 아니라 시험 환경에서 그린 것이므로 글꼴 두께와 간격은 실기기와 조금 다를 수 있다.

| 화면 | 밝게 | 어둡게 |
|---|---|---|
| 새 공책 · 공부 탭 | [보기](new-study-light.png) | |
| 새 공책 · 쓰기 탭 | [보기](new-write-light.png) | |
| 새 공책 · 계획 탭 ("세트 · 440쪽" 배지) | [보기](new-plan-light.png) | |
| 플래너 옵션 시트 | [보기](new-planner-options-light.png) | |
| 세이에스 코넬 · 목차 | [보기](cornell-toc-light.png) | |
| 세이에스 코넬 · 장 쪽 (물빛) | [보기](cornell-chapter-water-light.png) | |
| 세이에스 코넬 · 뒷쪽 (물빛) | [보기](cornell-back-water-light.png) | |
| 세이에스 코넬 · 장 쪽 (풀빛) | [보기](cornell-chapter-grass-light.png) | |
| 리걸 패드 · 크림 + 오른쪽 색인 탭 | [보기](legal-cream-light.png) | |
| 플래너 · 색인 | [보기](planner-index-light.png) | [보기](planner-index-dark.png) |
| 플래너 · 연간 달력 | [보기](planner-year-light.png) | [보기](planner-year-dark.png) |
| 플래너 · 월간 (3월) | [보기](planner-month-light.png) | [보기](planner-month-dark.png) |
| 플래너 · 주간 (10주) | [보기](planner-week-light.png) | [보기](planner-week-dark.png) |
| 플래너 · 일간 (3월 8일) | [보기](planner-day-light.png) | [보기](planner-day-dark.png) |
| 플래너 · 습관 기록표 | [보기](planner-habit-light.png) | [보기](planner-habit-dark.png) |
| 바로가기를 누른 직후 (3장 칸 반짝임) | [보기](shortcut-press-light.png) | |

## 사진을 찍으며 알게 된 것

- **물빛·풀빛**: 앱의 종이 색 선택지는 흰색·미색·연회색·연초록·검정뿐이다. 물빛은 선택지에 없어 사진에서만 `#E3EFFA`를 직접 넣었고, 풀빛은 앱의 '연초록'(`#E1F2DA`)이다. 물빛을 앱에서 고르게 하려면 종이 색 목록을 바꿔야 한다(디자인 변경이므로 소유자 결정 필요).
- **반짝임 사진**: 시험 시계에서는 반짝임이 몇 프레임 안에 끝난다. 그래서 눌림 상태(`model.pressed`)를 직접 넣고 한 프레임 뒤에 찍었다. 실제 손가락 탭으로 이동하는 경로는 이 사진에 포함되지 않았다(이동 결과는 같은 테스트에서 `followShortcut`으로 확인).
- **어둡게**: 세트 쪽은 종이 색이 고정이라 어두운 모드에서도 종이는 밝다. 위 도구 막대와 바탕만 어두워진다.
- **글꼴**: 쪽 안 글자는 모두 기본 글꼴(Roboto 계열)이다. 고정폭 머리글이나 명조 제목은 쓰지 않았다.
- **세이에스 코넬 줄**: 가는 줄·세로 보조선이 촘촘해 사진 축소 시 물결무늬처럼 보일 수 있다. 실기기에서 확인 필요.
