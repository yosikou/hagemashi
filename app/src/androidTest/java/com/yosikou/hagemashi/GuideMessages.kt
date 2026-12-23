package com.yosikou.hagemashi

internal data class GuideMessage(val short: String, val full: String)
internal data class GuideMessages(
    val friend: GuideMessage,
    val numbers: GuideMessage,
    val companion: GuideMessage,
    val caption: String
)

// All messages are written for the guide. No responses are requested from an AI service.
internal val guideMessages = mapOf(
    AppLanguage.JA to GuideMessages(
        GuideMessage("今日も記録できたね！ここまで続けてきたことを大切に、明日も自分のペースで進もうね。",
            "今日も記録できたね！ これまで続けてきたこと、わたしもうれしいよ。\n\n体重は68.9 kg、直近の平均も少しずつ目標に近づいているね。日々の揺れもあるから、無理せずこの調子でいこう。\n\n明日も気軽に測ってみよう！"),
        GuideMessage("記録がそろってきました。推移を冷静に見ながら、今の習慣を無理なく続けていきましょう。",
            "昨日までの7日間の平均体重は69.5 kgです。徐々に目標へ近づいています。今朝も普段どおり記録を続けましょう。"),
        GuideMessage("今日も続けられたね。焦らなくて大丈夫だよ。今夜はゆったり過ごして、また明日を迎えよう。",
            "今日も記録できたね。数字がどう動いても、続けられたことを大切にしていいよ。今夜はゆっくり休もう。"),
        "※架空の記録を使った表示例です。"
    ),
    AppLanguage.EN to GuideMessages(
        GuideMessage("You kept recording today! Let's keep going at your pace.",
            "You kept recording today! I'm glad you've stayed with it.\n\nYour latest reading is 68.9 kg and your recent average is moving toward your goal. Daily fluctuations are normal.\n\nLet's keep the routine going at your own pace tomorrow!"),
        GuideMessage("The trend is steady. Keep your routine consistent today.",
            "The seven-day average through yesterday is 69.5 kg. The trend is moving gradually toward your goal. Keep recording at your usual time."),
        GuideMessage("You're doing fine. Take it easy and rest well tonight.",
            "You showed up again today. It's okay to take things at your own pace. If you feel like it, have a restful evening."),
        "Display example using fictional records."
    ),
    AppLanguage.FR to GuideMessages(
        GuideMessage("Bravo d’avoir continué ! Avance à ton rythme demain.",
            "Bravo d’avoir continué ! Tes efforts me font plaisir.\n\nTa dernière mesure est de 68,9 kg et la moyenne récente se rapproche de ton objectif. Les fluctuations sont normales.\n\nContinuons à ton rythme demain !"),
        GuideMessage("La tendance est stable. Continuez votre routine habituelle.",
            "La moyenne des sept derniers jours jusqu’à hier est de 69,5 kg. Elle se rapproche progressivement de votre objectif. Continuez les relevés habituels."),
        GuideMessage("Tu avances à ton rythme. Repose-toi bien ce soir.",
            "Tu as continué aujourd’hui. Ça suffit pour ce soir. Si tu en as envie, prends le temps de te reposer."),
        "Exemple d’affichage avec des données fictives."
    ),
    AppLanguage.DE to GuideMessages(
        GuideMessage("Toll, dass du dranbleibst! Mach morgen in Ruhe weiter.",
            "Toll, dass du dranbleibst! Ich freue mich über deinen Einsatz.\n\nDein letzter Messwert beträgt 68,9 kg und der Durchschnitt nähert sich deinem Ziel. Schwankungen sind normal.\n\nMach morgen ganz in deinem Tempo weiter!"),
        GuideMessage("Der Verlauf ist stabil. Behalten Sie Ihre Routine bei.",
            "Der Sieben-Tage-Durchschnitt bis gestern liegt bei 69,5 kg. Der Verlauf nähert sich dem Ziel. Setzen Sie die üblichen Messungen fort."),
        GuideMessage("Du machst das gut. Ruh dich heute Abend entspannt aus.",
            "Du bist heute drangeblieben. Das reicht für heute. Wenn du magst, lass den Abend in Ruhe ausklingen."),
        "Anzeigebeispiel mit fiktiven Daten."
    ),
    AppLanguage.HI to GuideMessages(
        GuideMessage("आज फिर रिकॉर्ड किया, बहुत बढ़िया! अपनी गति से आगे बढ़ते रहो।",
            "आज फिर रिकॉर्ड किया, बहुत बढ़िया! तुम्हारी कोशिश देखकर मुझे खुशी हुई।\n\nआज का वज़न 68.9 kg है और हाल का औसत धीरे-धीरे लक्ष्य की ओर बढ़ रहा है। रोज़ के छोटे बदलाव स्वाभाविक हैं।\n\nकल भी अपनी गति से आगे बढ़ते हैं!"),
        GuideMessage("रुझान स्थिर है। आज भी अपनी नियमित आदत जारी रखें।",
            "कल तक के सात दिनों का औसत वज़न 69.5 kg है। रुझान धीरे-धीरे लक्ष्य की ओर बढ़ रहा है। सामान्य समय पर मापना जारी रखें।"),
        GuideMessage("आज अच्छा किया। अपनी गति से चलो और रात को आराम करो।",
            "आज भी तुमने रिकॉर्ड जारी रखा। अपनी गति से चलना ठीक है। मन हो तो आज रात आराम से बिताओ।"),
        "काल्पनिक रिकॉर्ड से बनाया गया प्रदर्शन उदाहरण।"
    ),
    AppLanguage.ZH to GuideMessages(
        GuideMessage("今天也坚持记录啦！为自己的努力开心吧。每天按自己的节奏慢慢来，明天也轻松继续努力吧。",
            "今天也坚持记录啦！我真为你开心。\n\n今天的体重为68.9 kg，近期平均值正慢慢接近你的目标。每天的波动很常见，别着急。\n\n明天也按照自己的节奏继续吧！"),
        GuideMessage("记录逐渐积累，变化趋势比较平稳。今天请保持平常的记录习惯，持续观察近期趋势即可。",
            "截至昨天的七日平均体重为69.5 kg，逐渐接近目标。今天按平常的时间继续测量即可。"),
        GuideMessage("今天也认真记录了呢。慢慢来就好，今晚可以安心休息，明天有空再按照自己的节奏继续吧。",
            "今天也坚持记录了。慢慢来就好。如果愿意，今晚就好好休息吧。"),
        "使用虚构记录的展示示例。"
    )
)
