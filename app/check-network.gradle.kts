// Scan shipped source sets, including fully qualified calls and imports with aliases.
// URI parsing, percent encoding and Android's content URIs do not open connections.
val checkNetworkIsolation = tasks.register("checkNetworkIsolation") {
    val sources = rootProject.fileTree(rootDir) {
        include("**/src/**/*.kt", "**/src/**/*.java")
        exclude("**/build/**", "**/src/test*/**", "**/src/androidTest*/**", "**/src/*Test/**")
        exclude("app/src/main/kotlin/tech/levian/body/platform/update/**")
    }
    inputs.files(sources)
    doLast {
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
