package com.viluong.trolyai

object VietnameseTextNormalizer {

    private val digitWords = mapOf(
        '0' to "không",
        '1' to "một",
        '2' to "hai",
        '3' to "ba",
        '4' to "bốn",
        '5' to "năm",
        '6' to "sáu",
        '7' to "bảy",
        '8' to "tám",
        '9' to "chín"
    )

    private val emojiMap = mapOf(
        "😀" to "mặt cười",
        "😂" to "cười ra nước mắt",
        "🤣" to "cười lăn lộn",
        "❤️" to "trái tim",
        "❤" to "trái tim",
        "👍" to "thích",
        "🙏" to "cảm ơn",
        "🔥" to "nóng bỏng",
        "🎉" to "chúc mừng",
        "😢" to "buồn",
        "😡" to "giận dữ",
        "💰" to "tiền"
    )

    fun normalizeForSpeech(
        rawText: String,
        readPhoneNumbers: Boolean = true,
        readMoneyAmounts: Boolean = true,
        readOtpDigits: Boolean = true,
        summarizeLongMessages: Boolean = true
    ): String {
        if (rawText.isBlank()) return ""

        var text = rawText.trim()

        if (summarizeLongMessages && text.length > 260) {
            text = summarizeText(text)
        }

        // Thay thế đường link
        text = text.replace(
            Regex("""https?://\S+|www\.\S+""", RegexOption.IGNORE_CASE),
            " có kèm đường link "
        )

        // Thay thế các biểu tượng cảm xúc phổ biến thành chữ
        emojiMap.forEach { (emoji, word) ->
            text = text.replace(emoji, " $word ")
        }

        // Đọc mã OTP (từ khóa otp/mã xác thực đi kèm dãy 4-8 chữ số)
        if (readOtpDigits) {
            text = text.replace(
                Regex("""(?i)\b(mã\s*(xác\s*thực|otp)|otp)\s*[:\-]?\s*(\d{4,8})\b""")
            ) { match ->
                val prefix = match.groupValues[1]
                val codeDigits = match.groupValues[3].mapNotNull { digitWords[it] }.joinToString(", ")
                "$prefix: $codeDigits"
            }
        }

        // Đọc số điện thoại Việt Nam (bắt đầu bằng 0 hoặc +84, độ dài 9-11 chữ số, có thể có khoảng trắng/dấu chấm/gạch ngang)
        if (readPhoneNumbers) {
            text = text.replace(
                Regex("""(?<!\w)(?:\+84|0)[\d\s.\-]{8,13}\d(?!\w)""")
            ) { match ->
                val digitsOnly = match.value.filter { it.isDigit() }
                if (digitsOnly.length in 9..11) {
                    val spokenDigits = digitsOnly.mapNotNull { digitWords[it] }.joinToString(", ")
                    "số điện thoại $spokenDigits"
                } else {
                    match.value
                }
            }
        }

        // Đọc số tiền (ví dụ 5.000.000, 5,000,000đ, 250k, 1.5tr, 2 triệu...)
        if (readMoneyAmounts) {
            text = normalizeMoneyExpressions(text)
        }

        // Ngưng nhịp tự nhiên theo dấu câu và xuống dòng
        text = text
            .replace("\n+", ". ")
            .replace(Regex("""([.!?…;:])\s*"""), "$1 ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        return text
    }

    fun formatNotificationAnnouncement(
        appName: String,
        sender: String?,
        content: String,
        readPhoneNumbers: Boolean = true,
        readMoneyAmounts: Boolean = true,
        readOtpDigits: Boolean = true,
        summarizeLongMessages: Boolean = true
    ): String {
        val cleanApp = appName.ifBlank { "ứng dụng" }.trim()
        val cleanSender = sender?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedBody = normalizeForSpeech(
            rawText = content,
            readPhoneNumbers = readPhoneNumbers,
            readMoneyAmounts = readMoneyAmounts,
            readOtpDigits = readOtpDigits,
            summarizeLongMessages = summarizeLongMessages
        )

        return if (cleanSender != null && cleanSender != cleanApp) {
            "Bạn có tin nhắn từ $cleanApp, $cleanSender: $normalizedBody"
        } else {
            "Bạn có thông báo từ $cleanApp: $normalizedBody"
        }
    }

    private fun summarizeText(text: String): String {
        val sentences = text.split(Regex("""(?<=[.!?…])\s+|\n+"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (sentences.size <= 2) {
            return text.take(220).trimEnd() + ". Nội dung còn dài, đã rút gọn."
        }
        val first = sentences.first()
        val last = sentences.last()
        return if (first == last) {
            first.take(220)
        } else {
            "$first. Tóm lại: $last"
        }
    }

    private fun normalizeMoneyExpressions(input: String): String {
        // Xử lý dạng số có dấu chấm/phẩy phân cách hàng nghìn kèm đơn vị tiền tệ (đ, vnđ, vnd, k, ngàn, triệu, tỷ)
        val currencyPattern = Regex(
            """(?i)(?<!\w)(\d{1,3}(?:[.,]\d{3})+|\d+(?:[.,]\d+)?)\s*(đ|vnđ|vnd|k|ngàn|nghìn|tr|triệu|tỷ)\b"""
        )
        var result = currencyPattern.replace(input) { match ->
            val rawNum = match.groupValues[1]
            val unit = match.groupValues[2].lowercase()
            val cleanedNumStr = rawNum.replace(".", "").replace(",", ".")
            val numericValue = cleanedNumStr.toDoubleOrNull()

            when (unit) {
                "k", "ngàn", "nghìn" -> {
                    if (numericValue != null) {
                        val vnd = (numericValue * 1_000).toLong()
                        "${numberToVietnameseWords(vnd)} đồng"
                    } else {
                        "${rawNum.replace(".", "")} nghìn đồng"
                    }
                }
                "tr", "triệu" -> {
                    if (numericValue != null) {
                        val vnd = (numericValue * 1_000_000).toLong()
                        "${numberToVietnameseWords(vnd)} đồng"
                    } else {
                        "${rawNum.replace(".", "")} triệu đồng"
                    }
                }
                "tỷ" -> {
                    if (numericValue != null) {
                        val vnd = (numericValue * 1_000_000_000).toLong()
                        "${numberToVietnameseWords(vnd)} đồng"
                    } else {
                        "${rawNum.replace(".", "")} tỷ đồng"
                    }
                }
                else -> {
                    val longVal = rawNum.replace(".", "").replace(",", "").toLongOrNull()
                    if (longVal != null) {
                        "${numberToVietnameseWords(longVal)} đồng"
                    } else {
                        "${rawNum.replace(".", "")} đồng"
                    }
                }
            }
        }

        // Xử lý dãy số có dấu chấm phân cách hàng nghìn đứng độc lập (ví dụ 5.000.000)
        val dottedNumberPattern = Regex("""(?<!\w)\d{1,3}(?:\.\d{3})+(?!\w)""")
        result = dottedNumberPattern.replace(result) { match ->
            val longVal = match.value.replace(".", "").toLongOrNull()
            if (longVal != null) numberToVietnameseWords(longVal) else match.value
        }

        return result
    }

    fun numberToVietnameseWords(number: Long): String {
        if (number == 0L) return "không"
        if (number < 0L) return "âm ${numberToVietnameseWords(-number)}"

        val billion = number / 1_000_000_000L
        val million = (number % 1_000_000_000L) / 1_000_000L
        val thousand = (number % 1_000_000L) / 1_000L
        val remainder = number % 1_000L

        val parts = mutableListOf<String>()
        if (billion > 0L) {
            parts.add("${readThreeDigits(billion.toInt(), hasHigherUnit = false)} tỷ")
        }
        if (million > 0L) {
            parts.add("${readThreeDigits(million.toInt(), hasHigherUnit = billion > 0L)} triệu")
        }
        if (thousand > 0L) {
            parts.add("${readThreeDigits(thousand.toInt(), hasHigherUnit = (billion + million) > 0L)} nghìn")
        }
        if (remainder > 0L) {
            parts.add(readThreeDigits(remainder.toInt(), hasHigherUnit = (billion + million + thousand) > 0L))
        }

        return parts.joinToString(" ").replace(Regex("""\s+"""), " ").trim()
    }

    private fun readThreeDigits(num: Int, hasHigherUnit: Boolean): String {
        val hundreds = num / 100
        val tens = (num % 100) / 10
        val units = num % 10

        val sb = StringBuilder()

        if (hundreds > 0 || hasHigherUnit) {
            sb.append(digitWords[hundreds.digitToChar()]).append(" trăm")
        }

        when (tens) {
            0 -> {
                if (units > 0 && (hundreds > 0 || hasHigherUnit)) {
                    sb.append(" lẻ")
                }
            }
            1 -> {
                sb.append(" mười")
            }
            else -> {
                sb.append(" ").append(digitWords[tens.digitToChar()]).append(" mươi")
            }
        }

        if (units > 0) {
            when (units) {
                1 -> {
                    if (tens > 1) sb.append(" mốt") else sb.append(" một")
                }
                4 -> {
                    if (tens > 1) sb.append(" tư") else sb.append(" bốn")
                }
                5 -> {
                    if (tens >= 1) sb.append(" lăm") else sb.append(" năm")
                }
                else -> {
                    sb.append(" ").append(digitWords[units.digitToChar()])
                }
            }
        }

        return sb.toString().trim()
    }
}
