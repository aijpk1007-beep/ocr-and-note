# 027 · S펜 버튼과 팝업

펜 버튼을 누른 채 획을 시작하면 그 획은 지우개로 처리한다. 버튼을 떼고 다음 획을 그리면 원래 도구를 쓴다. 화면에 닿기 전에 0.5초 동안 누르면 빠른 메뉴가 열린다. 공중에서 짧게 한 번 누르면 두 번째 누름을 0.3초 기다린 뒤 지우개를 켜거나 끈다. 두 번 누르면 빠른 메뉴가 열린다.

펜 패널 아래의 **S펜 버튼**에서 한 번 누르기와 길게 누르기를 각각 바꿀 수 있다. 삼성 기기에서 앱이 버튼 입력을 받지 못하면 설정 → 유용한 기능 → S펜 → 에어 커맨드에서 펜 버튼으로 열기를 끄세요.

## 화면 사진

Robolectric에서 PDF 교재를 열고 펜 버튼을 누른 화면과 **묶음 만들기 → 새 공책 추가** 화면을 촬영했다. 이름 창 바깥에 접촉 폭 180px인 손가락을 누른 뒤 펜이 가까이 있을 때 일반 손가락 접촉도 보냈다. 사진은 두 입력 후 창이 유지되는 상태를 보여 준다. 실제 손이나 펜은 표시되지 않는다.

| 화면 | 펜 패널 | 손바닥 입력 후 이름 창 |
|---|---|---|
| 폰 세로 | [밝게](phone-port-panel-light.png) · [어둡게](phone-port-panel-dark.png) | [밝게](phone-port-palm-light.png) · [어둡게](phone-port-palm-dark.png) |
| 폰 가로 | [밝게](phone-land-panel-light.png) · [어둡게](phone-land-panel-dark.png) | [밝게](phone-land-palm-light.png) · [어둡게](phone-land-palm-dark.png) |
| 태블릿 세로 | [밝게](tablet-port-panel-light.png) · [어둡게](tablet-port-panel-dark.png) | [밝게](tablet-port-palm-light.png) · [어둡게](tablet-port-palm-dark.png) |
| 태블릿 가로 | [밝게](tablet-land-panel-light.png) · [어둡게](tablet-land-panel-dark.png) | [밝게](tablet-land-palm-light.png) · [어둡게](tablet-land-palm-dark.png) |

## 실기기 확인

- S펜으로 글씨를 쓴 다음 버튼을 누르고 바로 지운다. 버튼을 떼고 원래 펜으로 이어 쓰는지 본다.
- 호버 중 한 번, 두 번, 길게 눌러 각 동작을 확인한다. 설정을 바꾼 뒤 앱을 다시 열어 선택이 유지되는지 확인한다.
- 이름 입력 중 손바닥을 화면에 대고 글씨를 쓴다. 펜으로 바깥을 누르면 창이 닫히는지 확인한다.
- 태블릿 도구 막대를 위·아래·옆으로 옮겨 펜과 도형 패널이 잘리지 않는지 확인한다. 폰에서는 기존 아래 시트와 닫기 동작을 확인한다.
