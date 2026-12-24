package java.net

object URLEncoder {
    fun encode(text: String, charset: String): String =
        (js("encodeURIComponent(text)") as String).replace("%20", "+")
            .replace(Regex("[!~'()]")) { "%" + it.value.single().code.toString(16).uppercase() }
}
