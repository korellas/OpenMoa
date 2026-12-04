# Samsung Core Services TextProvider 공개 API 규약

Samsung Core Services(`com.samsung.android.scs`)는 기기에 상주하는 온디바이스 텍스트 분석 서비스다.
서드파티가 쓰는 **공개 경로**는 실체 분석용 `ContentProvider` 하나와 기능 표를 위한 제공자 하나다. Android 표준
`ContentResolver.call()` 으로 요청하고 `Bundle` 로 응답받는다.

공개 경로라는 뜻은 다음으로 좁힌다.

- 제공자가 `exported="true"` 로 선언돼 있어 다른 앱이 해석할 수 있다.
- 호출에 필요한 권한의 protectionLevel이 `normal` 이다. 선언만 하면 설치 시 자동 부여되고, 승인 대화나 서명 일치가 필요 없다.
- 요청·응답이 전부 Android 표준 타입(`String`, `Bundle`, 기본 배열)이라 삼성 전용 클라이언트 라이브러리가 필요 없다.
- SMS 읽기 권한, 파트너 등록, API 키, 네트워크가 필요 없다. 앱이 이미 들고 있는 텍스트를 그대로 보낸다.

삼성이 이 경로에 SDK 문서 페이지를 내지 않았을 뿐, 접근 자체는 Android 의 공개·비공개 판정 기준을 그대로 따른다.
같은 APK 안의 다른 AI 제공자(`ai.suggestion`, `ai.search`, `ai.image`)는 권한이 signatureOrSystem 이라 서드파티가 닿지 못하고,
텍스트 제공자만 normal 등급으로 열려 있다.

- 적용 범위: Core Services `6.0.01.4` (versionCode 600104200)에서 관찰된 계약. 근거는 마지막 절에 있다.
- 이 문서는 호출 규약만 다룬다. 언제 무엇을 요청하고 실패를 어떻게 다루는지는 [`docs/otp-suggestion-routine.md`](otp-suggestion-routine.md) 에 있다.
- 호출 경로와 응답 규약은 갤럭시 실측으로 확인됐다 (`## 실측 결과`). «실측 필요» 표시가 없는 서술은 APK 에서 확인된 값이다.

## 연결

| 항목 | 값 |
| --- | --- |
| 방식 | `ContentResolver.call(uri, method, arg, extras)` |
| authority | `content://com.samsung.android.scs.ai.text` |
| 서비스 프로세스 | `:text` |
| `arg` | 사용하지 않음. `null` 을 넘긴다 |
| 요구 권한 | `com.samsung.android.scs.ai.text.permission.TEXT_PROVIDER` (normal) |

`query()` 는 항상 `null` 을 반환하고 `insert`·`update`·`delete` 도 같다. 이 제공자는 `call()` 전용이며
`method` 가 문자열 라우팅 키, `extras` 가 요청 본문, 반환 `Bundle` 이 응답 본문이다.
`method` 가 없거나 `extras` 가 null 이면 `resultCode=300`, 알 수 없는 `method` 이면 `resultCode=-4` 로 답한다.

### 매니페스트

```xml
<uses-permission android:name="com.samsung.android.scs.ai.text.permission.TEXT_PROVIDER"/>
<queries>
    <package android:name="com.samsung.android.scs"/>
    <provider android:authorities="com.samsung.android.scs.ai.text"/>
</queries>
```

Android 11 이상에서는 `<queries>` 없이는 제공자를 찾지 못한다. 권한은 normal 이므로 런타임 코드가 필요 없다.

### 기능 지원 사전 확인

제공자와 별도로 `content://com.samsung.android.scs.feature` 가 같은 방식으로 기능 표를 공개한다.
권한 `com.samsung.android.scs.permission.SUPPORTED_FEATURE_PROVIDER` (normal).

| 방향 | 키 | 형식 | 뜻 |
| --- | --- | --- | --- |
| 요청 | method | `featureSupportRequest` | 이 값이 아니면 응답 Bundle 자체가 null |
| 요청 | arg | String | 기능명, 예 `FEATURE_TEXT_GET_ENTITY` |
| 응답 | `isFeatureSupported` | boolean | 지원 여부 |
| 응답 | `constVersion` | int | 기능이 도입된 상수 버전. 미지정은 `-1` |

메서드별로 아래 표의 SINCE 값과 이 `constVersion` 을 비교하면 기기 버전에서 그 메서드가 있는지를 호출 전에 알 수 있다.

## 기능 일람

전체 기능은 텍스트를 받아 분석 결과를 돌려주는 형태이고, 인증번호와 계좌는 그중 일부다.
SINCE 는 `TextConst` 의 도입 버전 상수에 기록된 값이다. 상수가 없는 항목은 삼성이 별도 값을 두지 않은 것이다.

### 실체 추출

| method | SINCE | 입력 | 응답 |
| --- | --- | --- | --- |
| `getBasicEntity` | 2 | `string`, `entityTypeList`, `language`, `country`, `baseTime`, `requestType`, `hemisphere`, `startOfWeek` | 실체 값과 위치, 아래 부속 배열 |
| `getBasicEntityBulk` | 24 | 위와 같되 `string` 대신 `stringList` | 같은 키가 입력 건수만큼의 sublist |
| `getEntitySupported` | 8 | `language`, `country` | `textSupportedBoolean` |

`entityTypeList` 로 고르는 실체 종류:

| 값 | 용도 | SINCE |
| --- | --- | --- |
| `VERIFICATION_CODE` | 인증번호·OTP | 전용 상수 없음 |
| `PHONE_NUMBER` | 전화번호 | 9 |
| `BANK_ACCOUNT` | 계좌번호·송금 금액·은행명 | 9 |
| `EMAIL_ADDRESS` | 이메일 | 전용 상수 없음 |
| `URL` | URL | 전용 상수 없음 |
| `MAP_ADDRESS` | 도로명·지번 주소 | 전용 상수 없음 |
| `MAP_ADDRESS_POI` | 장소명. `poiMappableArray` 로 지도 매핑 가능 여부까지 | 10 |
| `DATE_TIME` | 날짜·시간 표현 | 전용 상수 없음 |
| `DATE_TIME_NUMERAL` | 숫자형 날짜 | 9 |
| `DATE_TIME_SEARCH` | 검색형 날짜 질의 | 22 |
| `UNIT` | 단위 붙은 수치 | 20 |
| `UPI_ID` | 인도 UPI 식별자 | 16 |

`전용 상수 없음` 은 `TextConst` 에 그 종류만의 도입 버전 상수가 없다는 뜻이다. 전용 상수가 있는 값은 아래 부속 키처럼 추가 버전에서 열렸다.

실체와 함께 채워지는 부속 키: `startDateList`, `endDateList`, `startLocalDateTimeList`, `endLocalDateTimeList`,
`unresolvedStartDateTimeUnitList`, `unresolvedEndDateTimeUnitList`, `repeatInfoList`, `recurrenceInfoList`,
`hasRecurrenceWithinRangeArray`, `hasYearArray`, `hasMonthArray`, `hasDayArray`, `isSpecialDayArray`,
`isRelativeList`, `poiMappableArray`, `bankNameList`, `bankAccountNumberList`, `bankTransferAmountList`,
`unitValue`, `unitSymbol`. 요청하지 않은 종류는 빈 배열로 온다.

### 형태소·구문 분석

| method | SINCE | 입력 | 응답 |
| --- | --- | --- | --- |
| `getBasicNlp` | 2 | `language`, `string`, `keepSyllable` | `sentenceRawTextList`, `sentencePositionList`, `wordRawTextList`, `wordPositionList`, `tokenRawTextList`, `tokenPositionList`, `tokenPosTagList`, `tokenStemList`, `tokenLemmaList`, `tokenMpTagsList` |
| `getBasicNlpToken` | 12 | 위와 같고 `lightModel` 추가 | `token*` 계열만 |
| `getBasicNlpSupported` | 9 | `language` | `textSupportedBoolean` |

`keepSyllable` 은 음절 분리 유지, `lightModel` 은 경량 모델 사용 여부다(기본 false).

### 키워드·문서 분류

| method | SINCE | 입력 | 응답 |
| --- | --- | --- | --- |
| `getKeyPhrase` | 3 | `language`, `string`, `requestType`, `actionType`, `userTags`, `extraInfo`, `topK`(기본 50) | `phraseTextList`, `phraseScoreArray` |
| `getKeyPhraseSupported` | 8 | `requestType`, `language` | `textSupportedBoolean` |
| `getCategoryClassify` | 5 | `language`, `country`, `requestType`, `string`(문자열 배열), `useRetvecModel`(기본 true) | `categoryNameList`, `categoryIdList`, `categoryScoreArray` |
| `getCategorySimilarity` | 5 | `language`, `country`, `requestType`, `sourceString`, `targetStringList`, `useRetvecModel`(기본 false) | `similarityArray`, `similarityScoreArray` |
| `getCategoryInfo` | 5 | `language`, `requestType` | 그 언어·종류에서 사용 가능한 `categoryNameList`, `categoryIdList` |
| `getCategorySupported` | 8 | `requestType`, `language`, `country` | `textSupportedBoolean` |

분류 점수가 필요하면 `getCategoryInfo` 로 가능한 카테고리 집합을 먼저 받고 `getCategoryClassify` 결과와 대조한다.

### 일정·리마인더

| method | SINCE | 입력 | 응답 |
| --- | --- | --- | --- |
| `getEvent` | 13 | `language`, `string` 또는 `sourceString` | `eventTitleList`, `eventLocationList`, `eventStartDateTimeList`, `eventEndDateTimeList`, `isAllDayList`, `untilFlagList`, `isRelativeList`, `cyclicTimeList`, `hasYearArray`, `hasMonthArray`, `hasDayArray`, `startIndexList`, `endtIndexList` |
| `getEventCategory` | 25 | `string`(문자열 배열) | `eventCategoryList` |
| `getEventSupported` | 13 | `language` | `textSupportedBoolean` |
| `getReminderEntity` | 23 | `language`, `string` | `reminderState`, `reminderPlace`, `startIndex`, `endIndex` |
| `getReminderEntitySupported` | 23 | `language` | `textSupportedBoolean` |

`getEvent` 는 반복 일정(`cyclicTimeList`)과 종일 여부까지 구조로 돌려준다. 키보드 입력 후보를 넘어
"내일 3시에 강남역" 같은 문장을 바로 일정 초안으로 바꿀 수 있는 경로다.

### 단위 변환·언어 판정

| method | SINCE | 입력 | 응답 |
| --- | --- | --- | --- |
| `convertUnit` | 19 | `number`(BigDecimal 직렬화), `source`, `target`, `country` | `unitType`, `unitName`, `unitSymbol`, `unitValue` |
| `getSupportedSymbolList` | 기록 없음 | `source` | `symbolList` |
| `detectLanguage` | 9 | `string` | `detectedLanguageText` |

`convertUnit` 은 값 객체를 `putSerializable(BigDecimal)` 으로 받아야 한다. 지원 기호는
`getSupportedSymbolList` 가 정본이고 이 문서에 옮기지 않는다.

## 실체 추출 상세

### 요청

| 키 | 형식 | 필수 | 동작 |
| --- | --- | --- | --- |
| `string` | String | 예 | 원문. 길이가 2 이상이어야 추출을 시도한다. 짧은 입력은 오류가 아니라 빈 결과 |
| `entityTypeList` | ArrayList\<String\> | 예 | 허용 값과 대소문자까지 일치해야 반영. 모르는 값은 조용히 버리고, 전부 모르거나 비면 성공에 빈 결과 |
| `language` | String | 아니오 | 비우면 서비스가 언어를 추정한다. 추정 실패는 빈 결과로 이어진다 |
| `country` | String | 아니오 | 비우면 언어 추정 결과 또는 기본 Locale 로 채운다 |
| `baseTime` | long | 아니오 | epoch 밀리초. 생략하면 `0` 이 그대로 쓰여 기준 시각이 1970년이 된다. 날짜 실체에 영향 |
| `requestType` | String | 아니오 | 날짜·시간 요청 구분 |
| `hemisphere` | String | 아니오 | 남/북반구 기준일 설정 |
| `startOfWeek` | String | 아니오 | 주 시작 요일. 생략 시 일요일 |

`callingPackage` 은 서비스가 `getCallingPackage()` 로 덮어쓰므로 넣지 않는다. 추출 경로에 호출자 패키지 허용 목록은 없고
이 값은 로그 용도로만 쓰였다. 언어와 국가가 서로 안 맞는 조합은 내부 표로 조정될 수 있다(«실측 필요»).

### 응답

`resultCode` 가 성공일 때 값은 **같은 순서의 평행 배열**로 들어온다. 인덱스로 대응시켜 읽는다.

| 키 | 형식 | 뜻 |
| --- | --- | --- |
| `resultCode` | int | 상태 |
| `entityTypeList` | ArrayList\<String\> | 실체 종류 |
| `textList` | ArrayList\<String\> | **추출된 원문 값** |
| `startIndexList` | ArrayList\<Int\> | 원문 시작 인덱스 |
| `endtIndexList` | ArrayList\<Int\> | 원문 끝 인덱스. 삼성 쪽 키 오타를 그대로 쓴다 |

값 저장에 `putSerializable` 을 쓰므로 읽기는 `getStringArrayList`·`getIntegerArrayList` 로 하면 된다.
Bulk 는 같은 키에 sublist 를 담으므로 `getSerializable` 로 받아 캐스팅해야 한다.

실기기에서 `VERIFICATION_CODE` 로 받은 모든 반환의 `startIndexList`·`endtIndexList` 가 `0~0` 이었다. `o0.a` 의 인덱스 필드가 기본값 0 으로 남는 생성 경로다. 인증번호 위치는 인덱스로 얻지 못하고 반환 값을 원문에서 `indexOf` 로 찾아야 한다. 날짜·좌표 계열은 «실측 필요»다.

## resultCode

| 값 | 이름 | 다루기 |
| --- | --- | --- |
| `1` | RESULT_SUCCESS | 성공. 빈 배열이면 정상 빈 결과 |
| `-1` | RESULT_FAIL | 서비스 내부 실패 |
| `-4` | RESULT_UNSUPPORTED_OPERATION | 알 수 없는 method |
| `300` | RESULT_MISSING_MANDATORY_FIELD | 필수 키 누락 |
| `500` | RESULT_SERVICE_EXCEPTION | 처리 중 Throwable |
| `700` | RESULT_INPUT_DATA_ERROR | 입력 데이터 오류 |

실패 응답에는 값 배열이 채워지지 않는다.

## 상태 분류

측정 기록과 제품 코드에서 아래 넷을 반드시 분리한다. 하나로 적으면 «서비스가 못 찾았다»와 «우리가 잘못 불렀다»가 구별되지 않는다.

| 상태 | 판정 | 측정으로 취급 |
| --- | --- | --- |
| 서비스 사용 불가 | `resolveContentProvider(authority)` 가 null | 아니오 |
| 호출 실패 | `SecurityException`, `IllegalArgumentException`, 기타 Exception | 아니오 |
| 응답 오류 | `resultCode != 1` | 아니오. 코드와 원문을 남긴다 |
| 정상 반환 | `resultCode == 1` | 예. 빈 배열도 정상 측정 |

«실측 필요»: 미설치·권한 거부·모델 미다운로드 상태에서 실제로 어떤 예외와 코드가 나오는지 아직 관찰하지 못했다.

## 한국어 인증번호 경로

한국어는 두 단계를 통과해야 한다.

1. **분류 게이트** — `ClassificationManager.KO_OTP_KEYWORDS` 가 본문에서 인증 표현을 찾는다. `인증번호`, `확인 코드`, `코드`, `확인`, `핀`, `OTP` 등이 포함돼 있다. 통과하지 못하면 후보를 내지 않는다.
2. **추출 패턴** — `VerificationCodeParser` 의 한국어 분기가 `PATTERN_SQUARE_KOREAN`, `PATTERN_FOUR_KOREAN` 으로 숫자를 고른다. 대괄호·`G-` 형태를 우선하고 4~8자리 숫자를 받으며 `회차` 뒤 숫자는 배제한다.

결과 성질:

- 인증 표현이 없는 본문은 오탐이 아니라 빈 결과. `예약번호 004281을 접수대에 말씀해 주세요.` → 후보 없음.
- 인증 표현이 있으면 **앞쪽에 나온 숫자**를 고른다. `주문 483921의 본인 확인 코드 064822를 입력하세요.` → `483921`. 기대값 `064822` 와 어긋나는 알려진 실패 지점.
- 선행 0 은 보존된다. `[한획테스트] 인증번호 004281을 입력하세요.` → `004281`.
- `language` 에 `ko` 를 명시하면 서비스 쪽 언어 추정을 건너뛴다. 추정 경로를 함께 보려면 비워 두고 `getEntitySupported` 결과를 따로 기록한다.
  단 실측에서 `language=ko` 로 영어 문장을 보내면 빈 결과가 나왔다. 한국어 게이트를 지나지 않기 때문이다. 영어 SMS 를 받으려면 `detectLanguage` 로 먼저 판정한 뒤 재요청해야 한다 («실측 필요»).
- 영숫자 코드는 지원하지 않는다. 실측에서 `A7B9Q2` 가 빈 결과가 됐고, 패턴은 4~8 자리 숫자만 받는다.

## 최소 호출

```kotlin
private val TEXT_URI = Uri.parse("content://com.samsung.android.scs.ai.text")

fun verificationCodes(text: String, language: String, country: String): List<String> {
    val extras = Bundle().apply {
        putString("string", text)
        putString("language", language)
        putString("country", country)
        putStringArrayList("entityTypeList", arrayListOf("VERIFICATION_CODE"))
        putLong("baseTime", System.currentTimeMillis())
    }
    val reply: Bundle = contentResolver.call(TEXT_URI, "getBasicEntity", null, extras)
        ?: error("응답 Bundle 없음")
    if (reply.getInt("resultCode") != 1) return emptyList()
    return reply.getStringArrayList("textList").orEmpty()
}
```

binder 대기 때문에 메인 스레드에서 호출하지 않는다. 첫 호출은 `:text` 프로세스 시작을 기다려 지연이 크다.

## 제품 적용 시 주의

- SMS 읽기 권한 없이, 앱이 이미 확보한 본문으로 인증번호를 얻는 경로다. 문자 수신 제안이 우리 키보드에 전달되는지는 별개 확인 대상이다.
- 이 계약에 신뢰도 점수는 없다. 인증번호의 인덱스는 실측에서 `0~0` 으로 돌아와 쓸 수 없으므로 원문 검색으로 대조한다.
- 서비스 버전과 constVersion 을 측정 기록에 남긴다. 삼성이 배포마다 동작을 바꿀 수 있고 같은 본문이 버전마다 다르게 나올 수 있다.
- 낮은 버전 기기에서는 제공자가 없거나 메서드가 `-4` 로 답할 수 있다. 그때 키보드 자체 규칙으로 돌아가는 경로가 필요하다.
- `:text` 별도 프로세스에서 동작한다. 서비스가 죽은 상태의 동작은 «실측 필요»다.

## 실측 결과

2026-12-03 스냅샷. 갤럭시 SM-F971N · Android 17 (API 37) · ko-KR · Core Services 6.0.01.4 (600104200) ·
`pe.aioo.entitytest` 1.3 (4). 합성 예문 48 건을 `entityTypeList=VERIFICATION_CODE` 로 보냈다.

- 제공자가 해석되고 호출이 권한 거부 없이 통과됐다. 서드파티 앱이 이 공개 경로를 실제로 쓸 수 있다는 게 확인됐다.
- `getEntitySupported(language=ko, country=KR)` → `textSupportedBoolean=true`.
- 인증번호 기대 14 건 중 11 건 일치. 선행 0(`004281`)·4 자리·8 자리·줄바꿈 뒤 코드·마스킹 전화와 섞인 문장까지 정확히 반환됐다.
- 인증번호 기대가 없는 34 건 전부 빈 결과였다. 오탐 0.
- 실패 3 건은 영어 문장 (`Your verification code is 482913.`), 영숫자 코드 (`A7B9Q2`), 여러 숫자 중 선택
  (`주문 483921의 본인 확인 코드 064822` → `483921`) 이다. 셋 모두 APK 규칙에서 미리 예측한 지점이고,
  로컬 규칙 재현이 낸 11/14 와 실측이 정확히 같았다. 이 정합성 덕분에 이후 판정은 로컬 재현으로 먼저 좁힐 수 있다.
- 모든 반환의 인덱스가 `0~0` 이었다.
- 같은 기기에서 Android `TextClassifier` 는 인증번호 기대 14 건에 후보 0 개였다. 이 경로가 Android 표준 분류보다 인증번호에서 앞선다.

이번 실측은 `VERIFICATION_CODE` 만 요청했다. 연락처·계좌·날짜 추출 정확도는 아직 미측정이고, 대조군의 빈 결과는
오탐 검사로만 의미가 있다.

## 검증 상태

| 항목 | 상태 |
| --- | --- |
| method·키·권한·protectionLevel | APK 관찰로 확정 |
| 한국어 분류 게이트와 추출 패턴 | APK 관찰로 확정. 실측이 합성 예문에서 예측과 같은 동작 |
| 서드파티 호출 가능 여부 | 실측으로 확인. 권한 거부 없음 |
| `VERIFICATION_CODE` 응답값 | 실측. `## 실측 결과` 참조 |
| 인덱스 배열 | 실측. `VERIFICATION_CODE` 에서 `0~0` |
| 연락처·계좌·날짜 응답값 | 미측정. `1.4 (5)` 복수 실체 검사로 채운다 |
| 미설치·권한 거부·모델 부재 시 동작 | 미측정 |
| 실 SMS 본문에 대한 동작 | 미측정 |
| 삼성 키보드가 실제 SMS 에서 제안하는 값 | 미측정 |

남은 실측은 `pe.aioo.entitytest` 로 같은 경로로 채운다. `1.4 (5)` 는 인증번호·전화번호·계좌·날짜를 한 번에 요청하는
복수 실체 검사를 담았다. 보고서는 Mink Store 배포 후 갤럭시에서 공유된다.

## 근거

- 아티팩트: `example/base(1).apk` = `com.samsung.android.scs` 6.0.01.4, versionCode 600104200,
  SHA-256 `f510b3c6c03f1143e7263320ca36a59c4174f7698e0fcebde20ad4497f23ff84`
- 계약 클래스: `com.samsung.android.scs.ai.text.TextProvider`, `…ai.sdkcommon.text.TextConst`,
  `…ai.sdkcommon.ResultCode`, `…scs.SupportedFeatureProvider`, `…ai.sdkcommon.feature.FeatureConst`,
  `l0.c`(실체 추출), `l0.a`(나머지 메서드), `o0.c`(실체 종류), `l0.c` 의 기능명 표
- 동작 클래스: `…ai.entityextraction.engine.classify.ClassificationManager`, `…extract.parser.VerificationCodeParser`
- 우리 쪽 구현: `entitytest/src/main/java/pe/aioo/entitytest/SamsungProbe.kt`
