# 룸메이드 원 안드로이드 앱

크롬으로 쓰던 `roommade-one.html` 을 그대로 띄우는 안드로이드 앱과, 홈 화면 **오늘 청소** 위젯이에요.

- 앱은 인터넷에 올라간 `https://roompacker.github.io/roompacker/roommade-one.html` 을 열어요.
  그래서 화면(html)을 고치면 앱을 다시 설치하지 않아도 바로 바뀌어요.
- 앱을 다시 설치해야 하는 건 이 `android-one` 폴더(앱 껍데기·위젯)를 고쳤을 때뿐이에요.
- 위젯 자료는 화면이 저장할 때마다(`save()`) 앞으로 7일치 청소 목록을 앱에 넘겨요. 리뷰용·노쇼는 빠져요.

## 받는 주소

https://github.com/roompacker/roompacker/releases/download/one-apk/roommade-one.apk

## 주의

- 앱을 **지우면** 앱 안 자료도 지워져요. 새 버전은 지우지 말고 덮어 설치하세요.
- 크롬 자료와 앱 자료는 따로 저장돼요. 옮길 때는 관리 → 💾 자료 → 백업 내보내기/가져오기를 써요.
- `app/roommade-one.keystore` 는 덮어 설치가 되도록 늘 같은 서명을 쓰기 위한 파일이에요. 플레이 스토어에 올릴 때는 비공개 열쇠로 바꿔야 해요.
