package pe.aioo.openmoa.hangul

import com.github.kimkevin.hangulparser.HangulParser

internal fun prioritizedPassage(strokes: List<SentenceStroke>, recent: Set<Int>,
                                retryPair: Pair<String, String>?): Int {
    val natural = strokes.filter { it.promptedDirection == null && it.expectedTap == false && it.sameKey }
    val counts = natural.mapNotNull { it.initialDirection() }.groupingBy { it }.eachCount()
    val missed = natural.filterNot { it.matches }.mapNotNull { it.intendedVowel }.groupingBy { it }.eachCount()
    val weakest = SwipeDirection.entries.minBy { counts[it] ?: 0 }
    val vowel = weakest.vowel.take(1)
    val candidates = measurementPassages.indices.filterNot { it in recent }
    if (natural.isEmpty() && retryPair == null) return candidates.first()
    val scores = candidates.associateWith { index ->
        val letters = measurementPassages[index].filter { it in '가'..'힣' }.map { HangulParser.disassemble(it) }
        val pairHits = if (retryPair == null) 0 else minOf(
            letters.count { it.first() == retryPair.first }, letters.count { it.first() == retryPair.second })
        val vowels = letters.groupingBy { it[1] }.eachCount()
        val errors = missed.entries.sumOf { (v, n) -> minOf(n, vowels[v] ?: 0) }
        val directionHits = if (natural.isEmpty()) 0 else vowels[vowel] ?: 0
        (pairHits > 0) to (pairHits + errors + directionHits).toDouble() / letters.size
    }
    return candidates.maxWith(compareBy<Int> { scores.getValue(it).first }.thenBy { scores.getValue(it).second })
}

internal val measurementPassages = listOf(
    "작은 배 위에서 왜가리를 보았다 쇠로 된 열쇠를 쥐고 궤짝을 열자 오래전에 인쇄한 지도가 나왔다 큰 포구의 등대를 찾아 키를 돌렸다",
    "옛 지도에는 꾀꼬리가 사는 숲과 쌍둥이 마을이 그려져 있었다 얘기를 듣던 아이의 표정이 환해졌다 뺨이 빨개진 꼬마가 까치처럼 폴짝 뛰었다",
    "웬일인지 뒤뜰에는 흰 나비가 모여 있었다 따뜻한 햇볕에 젖은 외투를 펴고 쉬며 시원한 바람을 쐬었다 차가 식자 코끝에 풀 냄새가 났다",
    "안녕하세요 반갑습니다 처음 뵙는 분께 따뜻한 차를 건넸다",
    "뜨거운 빵을 반으로 쪼개니 고소한 냄새가 퍼졌다 크림이 삐져나와 티스푼으로 떴다",
    "과일 가게 앞에서 잘 익은 꽈리를 들여다보았다",
    "밤새 내린 눈이 쌓여 뒷골목이 하얗게 변했다",
    "얼어붙은 웅덩이 곁에 작은 발자국이 쭉 이어졌다 토끼가 쫑긋 귀를 세우고 풀쩍 뛰었다",
    "두꺼운 외투를 여미고 꽁꽁 언 손을 주머니에 넣었다 친구는 빨간 코트를 꺼냈다",
    "희미한 새벽빛이 바위틈에 핀 꽃을 비췄다",
    "숲길을 걷다가 꿩이 날갯짓하는 소리를 들었다 키 큰 나무 틈으로 쪽빛 하늘이 보였다",
    "쾌청한 하늘 아래 개울물이 맑게 흘렀다",
    "얘야 이쪽에 앉아서 예쁜 조개껍데기를 골라 보렴",
    "짠 바닷물이 튀어 뺨을 닦고 눈을 깜빡였다 튜브를 꽉 잡자 파도가 철썩 부딪쳤다",
    "커다란 파도가 밀려오자 갈매기 떼가 위로 솟았다",
    "넓은 마루에 돗자리를 펴고 귤껍질을 벗겼다 쓴 차와 쿠키를 쟁반에 담았다",
    "묽은 흙에 물을 더하고 두 손으로 그릇을 빚었다",
    "둥근 찻잔에 차를 따르니 쌉쌀한 향이 났다",
    "의자에 앉아 휘파람을 불며 낡은 책을 읽었다 책 속에서 삐뚤빼뚤 쓴 쪽지가 툭 떨어졌다",
    "빽빽한 글씨 사이에 누군가 짧은 편지를 끼워 두었다",
    "연필을 깎아 종이 위에 꾹 눌러 답장을 썼다",
    "웨이터가 쟁반을 들고 창가의 빈자리를 가리켰다 카페 창밖에는 튤립이 활짝 피었다",
    "요리를 배우는 동생은 양파를 썰고 깨를 볶았다 뚜껑을 여니 코끝이 찡했다",
    "표고버섯과 팽이버섯을 푹 끓이니 국물이 깊어졌다",
    "빗방울이 굵어지자 처마 밑으로 뛰어들었다 켜 둔 등이 깜빡이고 빗물이 처마 끝에 맺혔다",
    "회색 구름 뒤로 잠깐 햇살이 비치고 무지개가 떴다",
    "축축해진 운동화를 벗고 마른 수건을 꺼냈다",
    "궤도 위를 달리던 기차가 천천히 역에 멈췄다",
    "휴가를 떠나는 가족이 커다란 가방을 끌고 내렸다 택시 기사가 트렁크를 열었다",
    "얘기를 나누며 걷다 보니 어느새 광장에 닿았다",
    "쁘띠라는 이름표를 단 강아지가 삐걱대는 대문 틈으로 코를 쏙 내밀었다",
    "똑딱 소리에 맞춰 짝을 지어 뛰니 쌀쌀한 체육관에서도 뺨에 땀이 났다",
    "계곡을 따라 캠핑장으로 내려오자 텐트 곁에 피워 둔 불이 탁탁 튀었다",
    "크레파스로 파란 코끼리를 그리자 꼬마가 뿌듯한 듯 코를 쭉 뻗어 보였다",
    "빼곡한 풀숲에서 뻐꾸기가 울고 찌르레기가 포르르 날아올랐다",
    "우유를 따른 컵에 코코아를 타고 쌉쌀한 초콜릿을 쪼개 넣었다",
    "예쁜 꽃씨를 뿌리던 아이가 얘는 커서 무슨 꽃이 되느냐고 물었다",
    "차표 두 장을 꼭 쥔 채 뛰어가자 기차가 짧은 경적을 울리며 터널로 들어갔다",
    "또띠아에 잘게 썬 파프리카를 얹고 치즈를 뿌려 팬에 살짝 구웠다",
    "휴게소에 차를 세우고 바퀴에 낀 돌을 빼내자 타이어 틈이 깨끗해졌다",
    "쬐끔 남은 볕에 쫄깃한 떡을 펴 놓자 까치가 깡충 내려앉았다",
    "쾌속선을 타고 부두에 닿자 뱃고동 소리에 맞춰 깃발이 펄럭였다",
    "작은 텃밭 끝에는 파란 싹이 돋았다",
    "밭 끝을 지난 아이는 따뜻한 볕에 손을 폈다",
    "볕 드는 작은 밭 끝에는 토마토가 익었다",
    "나는 텃밭 끝에서는 따뜻한 볕을 쬔다",
    "비가 와서 우산을 폈는데 얘는 왜 맨발로 뛰어왔을까",
    "회의가 끝나자 동료가 휴게실에서 차를 따라 주며 다음 주 계획을 물었다",
    "예매한 표를 쥐고 역에 갔더니 웬 꼬마가 엄마 품에서 까치발을 들었다",
    "새벽에 궤짝 뚜껑을 열어 보니 꽤 오래된 회중시계가 들어 있었다",
    "우유를 데워 놓고 식탁에 앉자 옆집 아이가 어제 학교에서 들은 얘기를 꺼냈다",
    "쌀쌀한 날씨에 뺨이 빨개진 동생이 쪼그려 앉아 뜰에 핀 꽃을 들여다봤다"
)
