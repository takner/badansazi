// Scan shipped source sets, including fully qualified calls and imports with aliases.
// URI parsing, percent encoding and Android's content URIs do not open connections.
val checkNetworkIsolation = tasks.register("checkNetworkIsolation") {
    val sources = rootProject.fileTree(rootDir) {
        include("**/src/**/*.kt", "**/src/**/*.java")
        exclude("**/build/**", "**/src/test*/**", "**/src/androidTest*/**", "**/src/*Test/**")
        exclude("app/src/main/kotlin/tech/levian/body/platform/update/**")
        exclude("app/src/main/kotlin/tech/levian/body/platform/video/**")
    }
    val updater = rootProject.fileTree(rootDir) {
        include("**/src/**/platform/update/**/*.kt", "**/src/**/platform/update/**/*.java")
        exclude("**/src/test*/**", "**/src/androidTest*/**", "**/build/**")
    }
    val videoEmbed = rootProject.fileTree(rootDir) {
        include("**/src/**/platform/video/**/*.kt", "**/src/**/platform/video/**/*.java")
        exclude("**/src/test*/**", "**/src/androidTest*/**", "**/build/**")
    }
    inputs.files(sources, updater, videoEmbed)
    doLast {
        val updatePackage = "tech.levian.body.platform.update"
        val allowed = setOf("contract.UpdateService", "model.UpdateCheck", "model.UpdateInfo", "model.InstallPermission",
            "model.InstallerResult", "model.DownloadResult", "model.UpdateFailure").map { "tech.levian.body.$it" }.toSet()
        val videoPackage = "tech.levian.body.platform.video"
        val videoAllowed = setOf("model.YoutubeLink", "R", "BuildConfig").map { "tech.levian.body.$it" }.toSet()
        val projectReference = Regex("""\btech\s*\.\s*levian\s*\.\s*body(?:\s*\.\s*(?:\w+|\*))*""")
        updater.forEach { file ->
            val source = file.readText().replace(Regex("""/\*[\s\S]*?\*/"""), "").replace("`", "")
            check(Regex("""(?m)^\s*package\s+tech\.levian\.body\.platform\.update\s*;?\s*$""").containsMatchIn(source))
            for (match in projectReference.findAll(source)) {
                val ref = match.value.filterNot(Char::isWhitespace)
                check(ref == updatePackage || ref.startsWith("$updatePackage.") || allowed.any { ref == it || ref.startsWith("$it.") }) {
                    "Updater references a non-update project API in ${file.name}: $ref"
                }
            }
        }
        videoEmbed.forEach { file ->
            val source = file.readText().replace(Regex("""/\*[\s\S]*?\*/"""), "").replace("`", "")
            check(Regex("""(?m)^\s*package\s+tech\.levian\.body\.platform\.video\s*;?\s*$""").containsMatchIn(source))
            for (match in projectReference.findAll(source)) {
                val ref = match.value.filterNot(Char::isWhitespace)
                check(ref == videoPackage || ref.startsWith("$videoPackage.") || videoAllowed.any { ref == it || ref.startsWith("$it.") }) {
                    "Video embed references a non-video project API in ${file.name}: $ref"
                }
            }
        }
        val network = Regex(
            """\b(?:(?:DownloadManager|WebView|HttpURLConnection|OkHttpClient|CronetEngine)\b|""" +
            """(?:openConnection|openStream|openSocket)\s*\(|java\.net\.(?!(?:URI|URLEncoder|URLDecoder)\b)|javax\.net\.|java\.nio\.channels\.(?:\*|\w*SocketChannel|DatagramChannel)|""" +
            """android\.(?:net\.(?:\*|http|ssl|wifi|nsd|sip|rtp|Network|ConnectivityManager|LocalSocket)|app\.DownloadManager|webkit\.(?:\*|WebView))|""" +
            """(?:okhttp3|retrofit2|io\.ktor\.client|org\.apache\.http|org\.chromium\.net|com\.android\.volley|com\.squareup\.okhttp|io\.grpc|io\.netty|com\.google\.firebase|coil3?\.network)\.)"""
        )
        val violations = sources.filter { network.containsMatchIn(it.readText()) }
        check(violations.isEmpty()) {
            "Network APIs belong in platform/update: " + violations.joinToString { it.relativeTo(rootDir).path }
        }
    }
}
tasks.named("preBuild").configure { dependsOn(checkNetworkIsolation) }
