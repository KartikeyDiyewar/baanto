import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.room)
}

/** A gradle property as a Java string literal for a BuildConfig field (empty when it is not set). */
fun stringProperty(name: String): String {
    val value = providers.gradleProperty(name).orNull.orEmpty()
    return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}

android {
    namespace = "com.expenses.app"
    compileSdk = 37

    defaultConfig {
        applicationId = providers.gradleProperty("app.applicationId").get()
        minSdk = 26
        targetSdk = 36
        versionCode = 7
        versionName = "0.4.0"

        val linkHost = providers.gradleProperty("app.linkHost").get()
        // The host links had before (app.oldLinkHost.<link host>): still opened, never used for a new link. The key
        // carries the link host, so an overridden app.linkHost does not inherit another server's old host. Without
        // one, the link host stands in, so the manifest's second host is only a repeat of the first.
        val oldLinkHost = providers.gradleProperty("app.oldLinkHost.$linkHost").orNull?.trim().orEmpty().ifEmpty { linkHost }
        buildConfigField("String", "LINK_HOST", "\"$linkHost\"")
        buildConfigField("String", "OLD_LINK_HOST", "\"$oldLinkHost\"")
        // The hosts of the App Link intent filter for friends' pay links (AndroidManifest.xml, docs/server.md 9.8).
        manifestPlaceholders["linkHost"] = linkHost
        manifestPlaceholders["oldLinkHost"] = oldLinkHost
        // Server, sign-in and push settings (docs/server.md 9.8). Placeholders come from gradle.properties.
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", stringProperty("app.googleWebClientId"))
        buildConfigField("String", "SUPABASE_URL", stringProperty("app.supabaseUrl"))
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", stringProperty("app.supabasePublishableKey"))
        buildConfigField("String", "FCM_PROJECT_ID", stringProperty("app.fcm.projectId"))
        buildConfigField("String", "FCM_APPLICATION_ID", stringProperty("app.fcm.applicationId"))
        buildConfigField("String", "FCM_API_KEY", stringProperty("app.fcm.apiKey"))
        buildConfigField("String", "FCM_SENDER_ID", stringProperty("app.fcm.senderId"))
        // The in-app update (v0.3.3, docs/releasing.md "In-app updates"): where releases are read from (blank turns the
        // check off, for a build that updates elsewhere) and the SHA-256 of the release certificate, so a build signed
        // with another key is never offered an update it could not install.
        buildConfigField("String", "UPDATE_RELEASES_URL", stringProperty("app.updateReleasesUrl"))
        buildConfigField("String", "UPDATE_CERT_SHA256", stringProperty("app.releaseCertSha256"))
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    // No dependency metadata block in the APK or bundle: it is encrypted with a Google key, so nobody else can read it,
    // and F-Droid refuses it.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // Release signing. The keystore and its password live only on the maintainer's machine (never in this repository):
    // the gradle property `app.release.keystoreProperties` names a properties file (storeFile, storePassword, keyAlias,
    // keyPassword), by default ~/.xpense-release/keystore.properties. Without it, `assembleRelease` makes an unsigned
    // APK, which is what anyone else building from source (and the open-source stores) gets.
    val releaseKeystore = File(
        providers.gradleProperty("app.release.keystoreProperties").orNull
            ?: "${System.getProperty("user.home")}/.xpense-release/keystore.properties",
    )
    val releaseSigning = if (releaseKeystore.isFile) {
        val keys = Properties().apply { releaseKeystore.inputStream().use { load(it) } }
        signingConfigs.create("release") {
            storeFile = File(keys.getProperty("storeFile"))
            storePassword = keys.getProperty("storePassword")
            keyAlias = keys.getProperty("keyAlias")
            keyPassword = keys.getProperty("keyPassword")
        }
    } else {
        null
    }

    buildTypes {
        debug {
            // Its own app id and version name, so a debug APK installs next to the released app and can never replace
            // it (both are signed with the same certificate).
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            buildConfigField("String", "API_BASE_URL", stringProperty("app.supabaseUrl"))
            // Debug unit tests still sign in through the mocked /v1/auth/dev route.
            buildConfigField("boolean", "DEV_SIGN_IN", "true")
            // The in-app update reads a local folder on the Mac (docs/releasing.md, "Trying it in a debug build"),
            // never GitHub: a debug build (its own app id) must never be offered the release app. No certificate pin:
            // the debug key signs it, and the downloaded APK must be signed like the installed app.
            buildConfigField("String", "UPDATE_RELEASES_URL", "\"http://10.0.2.2:8790/releases\"")
            buildConfigField("String", "UPDATE_CERT_SHA256", "\"\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("String", "API_BASE_URL", stringProperty("app.supabaseUrl"))
            buildConfigField("boolean", "DEV_SIGN_IN", "false")
            signingConfig = releaseSigning
        }
    }
}

room {
    // The database schema of every version is kept in app/schemas so later migrations can be written and tested.
    schemaDirectory("$projectDir/schemas")
}

// A release build must not ship a placeholder: a link built with a host nobody here owns would send a friend's token
// to a stranger, and a placeholder API or client id would make sign-in fail for everyone (docs/server.md 9.8).
val checkReleaseConfig = tasks.register("checkReleaseConfig") {
    val supabaseUrl = providers.gradleProperty("app.supabaseUrl").orElse("")
    val supabaseKey = providers.gradleProperty("app.supabasePublishableKey").orElse("")
    val googleWebClientId = providers.gradleProperty("app.googleWebClientId").orElse("")
    val linkHost = providers.gradleProperty("app.linkHost").orElse("")
    val oldLinkHost = providers.gradleProperty("app.oldLinkHost.${linkHost.get()}").orElse("")
    val updateReleasesUrl = providers.gradleProperty("app.updateReleasesUrl").orElse("")
    val releaseCert = providers.gradleProperty("app.releaseCertSha256").orElse("")
    doLast {
        val problems = buildList {
            val api = supabaseUrl.get()
            if (api.isBlank() || !api.startsWith("https://") || !api.contains("supabase.co")) {
                add("app.supabaseUrl is a placeholder or not https")
            }
            if (supabaseKey.get().isBlank() || supabaseKey.get().contains("service_role") || supabaseKey.get().startsWith("REPLACE_ME")) {
                add("app.supabasePublishableKey is missing or looks like a secret key")
            }
            if (googleWebClientId.get().startsWith("REPLACE_ME")) {
                add("app.googleWebClientId is a placeholder")
            }
            if (linkHost.get().isBlank() || linkHost.get() == "xpense.app") add("app.linkHost is the placeholder xpense.app")
            if (oldLinkHost.get().trim() == "xpense.app") add("app.oldLinkHost.${linkHost.get()} is the placeholder xpense.app")
            val updates = updateReleasesUrl.get().trim()
            if (updates.isNotEmpty() && !updates.startsWith("https://")) add("app.updateReleasesUrl is not https")
            if (updates.isNotEmpty() && !Regex("^[0-9a-f]{64}$").matches(releaseCert.get().trim())) {
                add("app.releaseCertSha256 is not a SHA-256 in lower-case hex")
            }
        }
        if (problems.isNotEmpty()) {
            throw GradleException("Release build stopped: " + problems.joinToString("; ") + ". See docs/server-setup.md.")
        }
    }
}
tasks.configureEach {
    if (name == "preReleaseBuild") dependsOn(checkReleaseConfig)
}

// The Room migration test builds old databases from the exported schemas (Robolectric does not see test assets).
tasks.withType<Test>().configureEach {
    val schemas = layout.projectDirectory.dir("schemas")
    systemProperty("room.schemas", schemas.asFile.absolutePath)
    // LiveServerTest runs only with -PliveApi=http://127.0.0.1:8787 (the local server from `npm run dev`).
    systemProperty("live.api", providers.gradleProperty("liveApi").getOrElse(""))
    inputs.files(fileTree(schemas)).withPropertyName("roomSchemas").withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
    implementation(project(":parser"))
    implementation(project(":splits"))
    implementation(project(":splitwise"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)

    // Splitting: the API client, Google sign-in through Credential Manager, and push without google-services.json.
    implementation(libs.okhttp)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
    implementation(libs.firebase.messaging)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
