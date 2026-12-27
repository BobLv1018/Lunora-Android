package com.lladlam.melox.ui.discovery

import java.time.LocalDateTime

internal data class DailyVerse(val text: String, val credit: String)
internal data class DailyGreeting(val salutation: String, val verse: DailyVerse, val festival: Festival? = null)

// A fixed calendar rotation works offline, including on the first launch of a new day.
private val verses = listOf(
    DailyVerse("明月松间照，清泉石上流。", "王维《山居秋暝》"),
    DailyVerse("海上生明月，天涯共此时。", "张九龄《望月怀远》"),
    DailyVerse("沾衣欲湿杏花雨，吹面不寒杨柳风。", "志南《绝句》"),
    DailyVerse("采菊东篱下，悠然见南山。", "陶渊明《饮酒·其五》"),
    DailyVerse("山光悦鸟性，潭影空人心。", "常建《题破山寺后禅院》"),
    DailyVerse("春水碧于天，画船听雨眠。", "韦庄《菩萨蛮》"),
    DailyVerse("小荷才露尖尖角，早有蜻蜓立上头。", "杨万里《小池》"),
    DailyVerse("大漠孤烟直，长河落日圆。", "王维《使至塞上》"),
    DailyVerse("夜来风雨声，花落知多少。", "孟浩然《春晓》"),
    DailyVerse("此曲只应天上有，人间能得几回闻。", "杜甫《赠花卿》"),
    DailyVerse("我见青山多妩媚，料青山见我应如是。", "辛弃疾《贺新郎》"),
    DailyVerse("两岸猿声啼不住，轻舟已过万重山。", "李白《早发白帝城》"),
    DailyVerse("行到水穷处，坐看云起时。", "王维《终南别业》"),
    DailyVerse("春风又绿江南岸，明月何时照我还。", "王安石《泊船瓜洲》"),
    DailyVerse("长风破浪会有时，直挂云帆济沧海。", "李白《行路难·其一》"),
    DailyVerse("人闲桂花落，夜静春山空。", "王维《鸟鸣涧》"),
    DailyVerse("几处早莺争暖树，谁家新燕啄春泥。", "白居易《钱塘湖春行》"),
    DailyVerse("一道残阳铺水中，半江瑟瑟半江红。", "白居易《暮江吟》"),
    DailyVerse("问渠那得清如许？为有源头活水来。", "朱熹《观书有感·其一》"),
    DailyVerse("随风潜入夜，润物细无声。", "杜甫《春夜喜雨》"),
    DailyVerse("星垂平野阔，月涌大江流。", "杜甫《旅夜书怀》"),
    DailyVerse("接天莲叶无穷碧，映日荷花别样红。", "杨万里《晓出净慈寺送林子方》"),
    DailyVerse("莫愁前路无知己，天下谁人不识君。", "高适《别董大·其一》"),
    DailyVerse("月出惊山鸟，时鸣春涧中。", "王维《鸟鸣涧》"),
    DailyVerse("千里莺啼绿映红，水村山郭酒旗风。", "杜牧《江南春》"),
    DailyVerse("欲穷千里目，更上一层楼。", "王之涣《登鹳雀楼》"),
    DailyVerse("山重水复疑无路，柳暗花明又一村。", "陆游《游山西村》"),
    DailyVerse("鸟宿池边树，僧敲月下门。", "贾岛《题李凝幽居》"),
    DailyVerse("落霞与孤鹜齐飞，秋水共长天一色。", "王勃《滕王阁序》"),
    DailyVerse("疏影横斜水清浅，暗香浮动月黄昏。", "林逋《山园小梅·其一》"),
    DailyVerse("但愿人长久，千里共婵娟。", "苏轼《水调歌头》"),
)

internal fun dailyGreeting(now: LocalDateTime): DailyGreeting {
    val greeting = when (now.hour) {
        in 5..6 -> "晨光初起，早安"
        in 7..10 -> "早上好"
        11 -> "午安"
        12 -> "正午好"
        13 -> "午后好"
        in 14..16 -> "下午好"
        in 17..18 -> "傍晚好"
        in 19..22 -> "晚上好"
        else -> "夜深了，慢慢听"
    }
    return DailyGreeting(greeting, verses[Math.floorMod(now.toLocalDate().toEpochDay(), verses.size.toLong()).toInt()])
}
