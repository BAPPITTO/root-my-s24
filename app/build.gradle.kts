plugins {
    alias(libs.plugins.agp.app)
    // Kotlin itself comes from AGP 9's built-in support; do not apply
    // org.jetbrains.kotlin.android. The root build predeclares the Compose and serialization
    // plugins to select the catalog's KGP version, which matters because Coil 3.5 ships class
    // metadata an older compiler refuses to read.
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktfmt)
}

ktfmt { kotlinLangStyle() }

kotlin {
    compilerOptions {
        // Material 3 Expressive has not landed in a stable material3 release; the
        // expressive surface is gated behind these annotations even in 1.5.0-alpha25.
        // Opting in once here beats sprinkling @OptIn through every screen.
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "androidx.compose.animation.ExperimentalSharedTransitionApi",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }
}

// The daemon compiles this module's signing certificate into SignInfo.kt and verifies
// the manager.apk it serves against it at runtime, so :manager must be signed with the
// same key as the rest of the module or InstallerVerifier rejects it.
//
// This is what org.lsposed.lsplugin.apksign did, written out: the same four Gradle properties, a
// store file resolved against the root project, the same signing config on every build type, and
// the same fall back to the debug key when there is no keystore -- which is every build that is
// not CI's, since the workflow appends these properties to gradle.properties itself. The plugin
// read them through Project.getProperties, deprecated in Gradle 9 and gone in Gradle 10, and 1.4
// is its last release, so the deprecation warning it printed four times per build had no version
// to upgrade to.
val keystore = providers.gradleProperty("androidStoreFile").map { rootProject.file(it) }.orNull
val signed = keystore?.exists() == true

if (!signed) {
    // `info` rather than a print: a local build has no keystore by design and says so on every
    // single run, which is noise in the one place a real warning has to be noticed.
    logger.info(
        "No keystore at ${keystore?.absolutePath ?: "androidStoreFile"}; signing with debug"
    )
}

val defaultManagerPackageName = rootProject.extra["defaultManagerPackageName"] as String
val injectedPackageName = rootProject.extra["injectedPackageName"] as String
@Suppress("UNCHECKED_CAST")
val versionHashProvider = rootProject.extra["versionHashProvider"] as Provider<String>

android {
    namespace = "cn.nanoturtle.rootmys9280.manager"

    // Native components of the DirtyFrag engine (netlink xfrm / splice / HMAC).
    // No public Java APIs expose these capabilities: IpSecManager manages the SA SPI,
    // alg_trunc_len, and UDP encapsulation ports, while splice(2)/vmsplice(2) are native-only.
    ndkVersion = "29.0.14206865"

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        // The SamTimer engine's Shizuku UserService requires AIDL (IRootService/IRootCallback).
        aidl = true
    }

    // Split packages by device family (separate variants).
    //
    // Each package is about 50 MB: 58.7 MB of KSU drivers and 5.7 MB of CVE payloads,
    // although each device needs only one driver and a few payloads. Build one package for
    // each of the six RootViewModel.Series families:
    //   all  Complete package (= original package, no variant suffix; fallback update channel/legacy devices)
    //   s24 / s25 / s23 / s26 / fold / w  Only that family's payloads and drivers
    // tools/split_assets.py distributes assets to src/<flavor>/assets/; main retains only
    // files shared by all families (root helper / licenses). All variants share versionCode,
    // applicationId, and signing key, so they can be installed over one another.
    flavorDimensions += "series"
    productFlavors {
        create("all") {
            dimension = "series"
            buildConfigField("String", "SERIES", "\"ALL\"")
        }
        create("s24") {
            dimension = "series"
            versionNameSuffix = "-s24"
            buildConfigField("String", "SERIES", "\"S24\"")
        }
        create("s25") {
            dimension = "series"
            versionNameSuffix = "-s25"
            buildConfigField("String", "SERIES", "\"S25\"")
        }
        create("s23") {
            dimension = "series"
            versionNameSuffix = "-s23"
            buildConfigField("String", "SERIES", "\"S23\"")
        }
        create("s26") {
            dimension = "series"
            versionNameSuffix = "-s26"
            buildConfigField("String", "SERIES", "\"S26\"")
        }
        create("fold") {
            dimension = "series"
            versionNameSuffix = "-fold"
            buildConfigField("String", "SERIES", "\"FOLD\"")
        }
        create("w") {
            dimension = "series"
            versionNameSuffix = "-w"
            buildConfigField("String", "SERIES", "\"W\"")
        }
        // Test channel: all payloads + the "untested payloads" switch enabled by default,
        // for testers willing to help verify them. Official family variants include only
        // payloads that have been tested on that family; untested payloads are available here.
        create("exp") {
            dimension = "series"
            versionNameSuffix = "-exp"
            buildConfigField("String", "SERIES", "\"EXP\"")
        }
        // One-to-one adaptation channel (channel=gamma, not public alpha/beta):
        // includes only the payload being adapted and is sent directly to a specific user for testing.
        create("gamma") {
            dimension = "series"
            buildConfigField("String", "SERIES", "\"GAMMA\"")
        }
    }

    // Firmware entries actually packaged in each flavor (generated by tools/split_assets.py).
    // The app filters the firmware list at runtime so every listed entry has a matching payload.
    val packagedEntriesByFlavor: Map<String, List<String>> = run {
        val f = file("series_entries.json")
        if (!f.exists()) {
            emptyMap()
        } else {
            @Suppress("UNCHECKED_CAST")
            val root = groovy.json.JsonSlurper().parse(f) as Map<String, Any?>
            @Suppress("UNCHECKED_CAST")
            (root["flavors"] as? Map<String, List<String>>) ?: emptyMap()
        }
    }
    productFlavors.all {
        val names = packagedEntriesByFlavor[name] ?: emptyList()
        buildConfigField("String", "PACKAGED_ENTRIES", "\"${names.joinToString(",")}\"")
    }

    defaultConfig {
        applicationId = "cn.nanoturtle.rootmys9280"
        // Which build this manager is: the repository on CI, the machine when built locally from
        // a modified tree, and the short commit either way. See GitCommitHashValueSource.
        // The version code is `git rev-list --count origin/master`, so a branch build and the
        // official build of the same depth are indistinguishable by number — and the manager and
        // the daemon are flashed separately, so they can be different builds of the same number.
        // This is what tells them apart, and the status page shows both.
        buildConfigField("String", "VERSION_HASH", """"${versionHashProvider.get()}"""")
        buildConfigField("String", "MANAGER_PACKAGE_NAME", "\"$defaultManagerPackageName\"")
        buildConfigField("String", "INJECTED_PACKAGE_NAME", "\"$injectedPackageName\"")

        // The languages this module is actually translated into, listed from the resource folders
        // that carry our own strings.xml. AssetManager.getLocales() cannot answer this: it reports
        // every locale any dependency ships a resource for — AndroidX alone drags in dozens — plus
        // the pseudo-locales, so a picker built from it offers languages the app has never seen.
        //
        // English is added by hand because it is not in a `values-xx` folder to be found: it lives
        // in `values/`, the base the others fall back to. Scanning alone therefore listed every
        // language the app has *except* the one it is written in — and a picker without English is
        // one that someone who switched to Polish to see how it looked cannot use to switch back.
        val translations =
            (listOf("en") +
                    file("src/main/res")
                        .listFiles()
                        .orEmpty()
                        .filter { it.isDirectory && it.name.startsWith("values-") }
                        .filter { File(it, "strings.xml").exists() }
                        .map { it.name.removePrefix("values-").replace("-r", "-") })
                .sorted()
        buildConfigField("String", "TRANSLATIONS", "\"${translations.joinToString(",")}\"")
    }

    // ic_launcher.xml references @drawable/ic_statue_monochrome, which lives in the
    // daemon's resources. Any name collision between the two resource sets becomes a
    // build error, so keep additions on the daemon side namespaced.
    packaging {
        resources {
            excludes += "META-INF/**"
            // Java resources only, so it is inert against the Android artifact, which ships its
            // public suffix list under assets/. Pinning the JVM variant would move that list back
            // to okhttp3/internal/publicsuffix/ and this line would then delete it.
            excludes += "okhttp3/**"
            excludes += "kotlin/**"
            excludes += "**.properties"
            excludes += "**.bin"
        }
    }

    dependenciesInfo.includeInApk = false

    if (signed) {
        signingConfigs.create("apksign") {
            storeFile = keystore
            storePassword = providers.gradleProperty("androidStorePassword").orNull
            keyAlias = providers.gradleProperty("androidKeyAlias").orNull
            keyPassword = providers.gradleProperty("androidKeyPassword").orNull
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles("proguard-rules.pro")
        }
        // Every build type, not just release: the daemon reads this config back off whichever
        // variant it is building to embed the certificate, so debug has to carry one too.
        configureEach {
            signingConfig = signingConfigs.getByName(if (signed) "apksign" else "debug")
        }
    }
}

dependencies {
    implementation(projects.services.managerService)
    implementation(projects.managerUi)

    implementation(libs.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.dnsoverhttps)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)

    // The Compose BOM aligns every androidx.compose.* artifact; none of them is
    // pinned individually in the version catalog.
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.bundles.compose)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)

    // Wireless debugging TLS pairing (self-signed certificate, SPAKE2 native library).
    implementation(libs.bouncycastle.bcpkix)
    implementation(libs.bouncycastle.bcprov)

    // Lift hidden API restrictions (Conscrypt.exportKeyingMaterial), using the same approach as Shizuku.
    implementation(libs.hiddenapibypass)

    // Tooling dependencies, debug builds only, for UI previews.
    debugImplementation(libs.androidx.compose.ui.tooling)
}
