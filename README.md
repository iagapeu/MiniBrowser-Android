# Mini Browser for Android / Fire HD

가족 대시보드·사진 앨범용 **전체화면 키오스크 브라우저**입니다. (Freeware)
Fully Kiosk Browser처럼 항상 켜 두고, 등록한 사이트를 바로 보여 줍니다.

제작: Kim Hyun Chul (김현철) · http://kimhyunchul.co.kr · https://blog.naver.com/iagapeu

## 설치 (주소만 입력)

### 파이어 HD 10 (Fire OS)
1. 앱스토어에서 **Downloader** 앱을 설치하고 엽니다.
2. 주소 칸에 아래를 그대로 입력하고 **Go**:

   `https://raw.githubusercontent.com/iagapeu/MiniBrowser-Android/main/MiniBrowser.apk`

3. 다운로드가 끝나면 설치 화면이 열립니다. "알 수 없는 앱 설치" 허용을 물으면 Downloader에 허용하고 설치합니다.
4. 처음 실행하면 **권한 점검** 화면이 열립니다. 모두 허용하세요.

### 일반 안드로이드 폰·태블릿
기기의 크롬에서 위 주소를 열면 APK가 내려받아집니다. 열어서 설치하세요.

## 주요 기능
- 전체화면(상태바·내비게이션바 숨김), 화면 항상 켜짐 (충전 중에만 켜기도 선택 가능)
- 등록한 사이트를 홈 화면 버튼으로 표시, 시작 페이지 지정
- 권한 점검 화면: 카메라·마이크·위치·저장공간·배터리 최적화 제외·부팅 자동 실행·앱 설치 허용 상태를 확인하고 눌러서 허용
- 웹페이지가 카메라·마이크·위치를 요청하면 허용/항상 허용/거부 선택
- 부팅 시 자동 실행, 연결이 끊기면 15초마다 자동 재시도, 자동 새로고침
- 파일 선택(사진 올리기), 전체화면 동영상, 다운로드
- 앱 안에서 **업데이트 확인** → 내려받기 → 설치
- 설정 파일을 공용 폴더(`/sdcard/ArchiKHC/MiniBrowser/settings.json`)에 두면 백업·복사가 쉽습니다.

## 메뉴 여는 법
- 모서리의 반투명 ☰ 버튼
- 화면 네 모서리 중 한 곳을 5번 빠르게 터치
- 키보드 F10 / 메뉴 키 (F5 새로고침, Ctrl+L 주소 입력)

## 항상 켜 두려면
1. 설정 → 화면 켜 두기 → **항상 켜짐**
2. 권한 점검 → **배터리 최적화 제외**, **다른 앱 위에 표시** 허용
3. 필요하면 설정 → 화면 고정 (다른 앱으로 못 나가게)

## 업데이트 배포 (제작자용)
```
./release.sh 2 1.0.1        # 버전 올리고 빌드, MiniBrowser.apk와 version.json 갱신
git add -A && git commit -m "v1.0.1" && git push
```
기기의 앱은 하루 한 번(또는 메뉴 → 업데이트 확인) `version.json`을 읽어 새 버전이 있으면 알려 줍니다.

## 직접 빌드
Gradle·Android Studio 없이 빌드됩니다. (Debian/Ubuntu)
```
sudo apt-get install -y default-jdk-headless aapt apksigner zipalign libandroid-23-java dalvik-exchange
./build.sh          # build/MiniBrowser.apk 생성 (서명키가 없으면 keys/ 에 새로 만듭니다)
```

## 서명키 주의
- `keys/minibrowser.jks` 는 **저장소에 올리지 마세요** (`.gitignore`에 제외되어 있음). 
- 이 파일을 잃어버리면 새 버전을 "업데이트"로 설치할 수 없습니다 (지우고 다시 설치해야 함). 안전한 곳에 따로 보관하세요.

## 참고
- 저장소는 **공개(Public)** 여야 주소만으로 내려받을 수 있습니다.
- 웹페이지의 알림(Notification) 기능은 안드로이드 WebView가 지원하지 않아 동작하지 않습니다.
