# p59.0.P.Rotakey — 프로젝트 규칙

상위 `D:\02.Works\04.Codex\AGENTS.md` 핵심 규칙을 따르며, 이 파일이 우선한다.

## 개요
- 개인용 안드로이드 비밀번호 관리 앱 **Rotakey** (applicationId `com.jwchoi.rotakey`).
- 기준 명세: `docs/SPEC.md` (원문 + "결정 사항" 절). **명세와 다르게 구현해야 하면 먼저 사용자 확인**.
- 사용성 최우선(D0): 사용자는 마스터 비밀번호 하나만 기억. 사용자 조작 최소화, 단순·명확한 UI.

## 빌드 환경 (확인됨 2026-12-18)
- Gradle wrapper 8.14.3, AGP 8.13.0, Kotlin 2.2.20, compileSdk/targetSdk 36, minSdk 26, JDK 21(Adoptium), JVM target 17.
- Compose BOM 2025.06.01, Material 3. 단일 Activity(FragmentActivity) + 자체 백스택 내비게이션(`ui/AppRoot.kt`).
- 빌드: `gradlew.bat :app:assembleDebug` / 단위 테스트: `gradlew.bat :app:testDebugUnitTest`
- 기기 테스트(androidTest, Argon2 교차검증)는 실기기 연결 필요.

## 보안 불변 조건 (변경 금지)
- INTERNET 권한·네트워크 라이브러리·접근성 서비스·SYSTEM_ALERT_WINDOW 금지.
- 평문 비밀번호를 파일/로그/SharedPreferences/알림에 남기지 않는다. `Log.*` 사용 금지.
- 암호 알고리즘 직접 구현 금지(javax.crypto, Argon2Kt, Keystore만 조립). 난수는 SecureRandom.
- 금고 파일 형식(`vault/VaultFormat.kt`)을 바꾸면 형식 버전을 올리고 구버전 읽기를 유지한다. AAD 범위는 결정 D2.

## 구조
- `crypto/` KDF·AES-GCM, `vault/` 파일형식·봉투암호화·원자적 저장·세션, `model/` 데이터·순수 연산,
  `generator/` 생성기·규칙검사, `security/` Keystore·생체·클립보드·Prefs, `ui/` Compose 화면.
- 순수 로직(`crypto`, `vault` 중 Session 제외, `model`, `generator`)은 JVM 단위 테스트 대상(`app/src/test`).

## 인코딩
- Kotlin/XML/MD는 UTF-8(BOM 없음). (VC++ BOM 규칙은 이 프로젝트에 해당 없음)
