# Bible Today

예배에서 읽은 구절을 골라 설교 제목과 함께 저장하고, 나중에 날짜별로 다시 읽는 Android 앱입니다. 같은 장의 번역본을 나란히 비교하거나 찬송가 645곡을 번호·제목으로 찾을 수 있습니다.

| 성경 읽기 | 찬송가 찾기 |
|:---:|:---:|
| <img src="docs/screenshots/reader.webp" alt="창세기 1장, 번역 비교 스위치와 설교 구절 선택 버튼" width="292"> | <img src="docs/screenshots/hymns.webp" alt="찬송가 번호·제목 검색창과 곡 목록" width="292"> |
| 책·장·번역본을 고르고, 설교에 담을 구절을 선택합니다. | 곡을 번호나 제목으로 찾아 듣거나 연속 듣기를 엽니다. |

*Bible Today 1.0.0의 Android UI입니다. 왼쪽에 표시된 PLAY X 번역은 김무송의 번역입니다. [원문과 이용 조건](https://github.com/PLAYX1/playx-bible)*

## 설치

- **처음 설치**는 Android 8.0 이상에서 [정식 APK](https://github.com/SMSM237/bible-today/releases/download/v1.0.0/BibleToday-1.0.0-release.apk)를 엽니다.
- **기존 디버그판에서 전환**할 때는 Android 13 이상에서 기존 앱을 둔 채 [전환용 APK](https://github.com/SMSM237/bible-today/releases/download/v1.0.0/BibleToday-1.0.0-update-from-debug.apk)를 한 번 설치합니다. 설교 기록과 설정은 기기에 유지됩니다. 이후 업데이트에는 일반 정식 APK를 사용합니다. [Android 서명 키 전환 안내](https://source.android.com/docs/security/features/apksigning/v3)

두 파일 모두 SMSM 정식 키로 서명했습니다. 전환용 APK는 이 프로젝트의 기존 디버그판 서명에서 정식 서명으로 넘어갈 수 있도록 서명 이력을 포함합니다.

색상·글꼴·다크 모드의 기준은 [디자인 문서](DESIGN.md)에서 확인할 수 있습니다.

## 사용

1. **오늘 → 설교 기록하기** 또는 **성경 → 설교 구절 선택**에서 제목을 입력합니다. 본문을 눌러 구절을 선택하거나 해제할 수 있습니다. 여러 장에서 구절을 골라 **설교 저장**으로 한 번에 저장합니다. 첫 구절을 선택한 기기 현지 날짜로 기록합니다.
2. **기록**에서 날짜별 제목, 저장한 판본의 본문과 영상 링크를 엽니다. 한 날짜에 여러 설교를 저장할 수 있습니다.
3. **설정 → YouTube 채널**에 YouTube에서 공유한 채널 링크나 `@핸들`을 붙여 넣고 **채널 저장**을 누릅니다. 인터넷에 연결돼 있으면 앱이 채널을 확인합니다. UC로 시작하는 기존 채널 ID도 사용할 수 있습니다. 설교 다음 날부터 여섯째 날까지 현지 시간 저녁 8시 이후 조건이 충족될 때 하루 한 번 공개 업로드를 확인합니다. 절전·오프라인 상태나 앱 강제 종료는 실행 시점에 영향을 줍니다.
4. **설정 → 읽기 번역본**에서 새 기록에 사용할 판본을 고릅니다. 저장한 기록은 당시의 판본을 유지합니다.
5. **성경 → 읽을 번역본**에서 영어 성경을 선택하거나 **개역개정**과 **새번역**의 현재 장을 앱 안에서 엽니다. 두 한글 판본은 **번역본 선택 → 개역개정 · 새번역 온라인 대조**에서 나란히 읽을 수 있습니다.
6. **찬송가**에서 1~645장 중 번호나 제목으로 찾습니다. **YouTube에서 듣기**는 해당 곡을, **연속 듣기**는 이전 교회 앱에서 쓰던 재생목록을 엽니다. **가사·악보 (공회 앱)**에서 한국찬송가공회 공식 앱을 찾을 수 있습니다.
7. **설정 → 화면 모드**에서 **시스템 설정 따르기**, **라이트**, **다크**를 선택합니다. 앱을 다시 열어도 선택이 유지됩니다.

**성경**을 읽거나 설교를 작성할 때 본문 위 **번역 비교**를 켜면 현재 장의 구절마다 선택한 번역본이 펼쳐집니다. **번역본 선택**에서 비교할 판본을 함께 체크할 수 있습니다. 스위치를 끄면 비교 본문이 한꺼번에 접힙니다. 오프라인 비교는 PLAY X, 개역한글, 영어 WEB을 지원합니다. 절 번호가 다른 곳에는 비교 번역본의 장절이 표시됩니다.

자동 요약을 만들려면 필수 포함 항목과 설교 자막 또는 원고를 확보하는 방식을 정해야 합니다. YouTube 공식 자막 다운로드에는 해당 영상의 편집 권한이 필요합니다. [YouTube 자막 API](https://developers.google.com/youtube/data/reference/rest/v3/captions/download)

## 성경 데이터

| 판본 | 수록 | 이용 조건 |
| --- | --- | --- |
| PLAY X 번역(플레이엑스) · 번역 김무송 | 2026.11.16 공개 스냅샷 · 66권 1,189장 31,104개 단일 절 | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) · [공개 데이터](https://github.com/PLAYX1/playx-bible) |
| 성경전서 개역한글판 · 대한성서공회 | 1961년판 · 66권 1,189장 31,102절 · [인쇄본 발행 정보](https://www.bskorea.or.kr/prog/catalogue_detail.php?device=pc&sn=214) | [대한성서공회 이용 안내](https://www.bskorea.or.kr/bbs/board.php?bo_table=copyright_faq&wr_id=5) · [디지털 수록본](https://github.com/bluesaurel/Korean-Bible-1961-KRV) |
| World English Bible · Protestant Edition | 영어 · 66권 1,189장 31,098개 본문 절 · 오프라인 | [공식 데이터](https://ebible.org/Scriptures/details.php?id=engwebp) · [Public Domain](https://ebible.org/engwebp/copyright.htm) |
| 성경전서 개역개정판 · 대한성서공회 | [공식 온라인 본문](https://bible.bskorea.or.kr/bible/NKRV/GEN.1) | [공회 저작권 안내](https://bible.bskorea.or.kr/copyright_notice) |
| 성경전서 새번역 · 대한성서공회 | [공식 온라인 본문](https://bible.bskorea.or.kr/bible/RNKSV/GEN.1) | [공회 저작권 안내](https://bible.bskorea.or.kr/copyright_notice) |

오프라인 판본은 기존 번호와 본문을 SQLite에 보존합니다. PLAY X의 개별 절과 겹치는 범위 표기 11개와 숫자 절 번호가 없는 항목 1개는 원래 키와 함께 `playx_source_extra`에 보존했습니다. WEB 원본에서 본문이 비어 있는 절 번호 5개는 건너뛰었습니다. 출처, 판본별 스냅샷 SHA-256과 재생성 코드는 [tools/build_bible.py](tools/build_bible.py)에 있습니다.

정식판에 사용한 원본 세 개는 `tools/sources/`에 있습니다. 프로젝트 폴더에서 다음 명령으로 내장 DB를 재생성할 수 있습니다.

```powershell
python tools/build_bible.py tools/sources/playx.json tools/sources/krv.json app/src/main/assets/scripture-v2.sqlite --webp tools/sources/engwebp_vpl.zip
```

앱에 내장된 개역한글은 1961년판입니다. 개역개정은 이를 개정해 1998년에 처음 출간한 판본입니다. [대한성서공회 개정 과정](https://bskorea.or.kr/biblecom/bibcome05_08.php)

개역개정과 새번역은 인터넷에 연결하면 앱 안에서 공회 공식 페이지로 읽을 수 있습니다. 창 상단에서 원래 성경 화면으로 돌아가거나 브라우저에서 열 수 있습니다. 개역개정 본문을 기기에 수록하려면 대한성서공회 사용 허가가 필요합니다. [전권 사용 허가 절차](https://bskorea.or.kr/bbs/board.php?bo_table=copyright_faq&wr_id=7)

설교 기록과 채널 설정은 기기에 저장됩니다. 자동 확인 시 등록한 채널 ID로 YouTube 공개 피드를 가져오며, 제목과 구절 비교는 기기에서 수행합니다. [YouTube 업로드 피드 형식](https://developers.google.com/youtube/data/guides/push_notifications)

## 찬송가 데이터

21세기 새찬송가의 645곡 번호와 제목은 오프라인에서 검색할 수 있습니다. 이전 교회 앱의 곡별 영상 643개를 다시 연결하고 47장, 493장은 공회의 공식 영상으로 채웠습니다. 가사와 악보는 한국찬송가공회 공식 앱에서 제공합니다. [공회 찬송가 목록](https://www.hymnkorea.org/105) · [공회 앱](https://play.google.com/store/apps/details?id=com.hymnkorea.archive)

이전 교회 앱의 `assets/content/hymnal/youtube_playlist.json`에서 [tools/build_hymnal.py](tools/build_hymnal.py)로 번호·제목·영상 색인을 재생성할 수 있습니다.

## 빌드

정식판은 JDK 17과 Android SDK API 36이 설치된 Windows 환경에서 빌드하고 서명합니다. 서명 도구는 `ANDROID_HOME`에 지정한 SDK의 Build Tools 36.0.0을 사용합니다.

```powershell
.\gradlew.bat :app:assembleRelease
.\tools\sign_release.ps1
```

다음 버전에서는 `app/build.gradle`의 `versionCode`와 `versionName`을 올립니다. 기존 설치본을 업데이트하려면 프로젝트의 `.release-signing/`에 있는 같은 키를 사용합니다. 보호된 암호는 키를 만든 Windows 계정에서 열 수 있습니다.

## 확인한 동작

- 1.0.0은 정식 서명과 디버그 비활성화를 확인했습니다. Android 16 에뮬레이터에서 0.4.3에 전환용 APK를 설치한 뒤 설교 본문, 영상 링크, YouTube 채널과 다크 모드 설정이 유지됐습니다. 일반 정식 APK로 이어서 업데이트했고, 신규 설치에서도 오프라인 번역 비교, 여러 구절 저장과 다시 열기, 찬송가 검색을 확인했습니다.
- 폴드8 실기기와 운영 채널의 6일 연속 예약 확인은 남아 있습니다.

## 개발자와 라이선스

개발자 **SMSM** · Copyright © 2026 SMSM. SMSM이 작성한 코드와 문서는 [MIT 라이선스](LICENSE)로 배포합니다. 소프트웨어의 사본이나 중요한 부분을 배포할 때는 저작권 고지와 라이선스 전문을 포함해 주세요. 성경 번역문은 위 판본별 조건을 따릅니다. 폰트와 아이콘의 개별 고지는 [앱 자산](app/src/main/assets)에 수록되어 있습니다.
