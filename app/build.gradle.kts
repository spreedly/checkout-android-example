import java.net.URI
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

val apiKeys =
    Properties().apply {
        val keystoreFile = rootProject.file("apikeys.properties")
        val exampleKeystoreFile = rootProject.file("apikeys.properties.example")
        when {
            keystoreFile.exists() -> {
                keystoreFile.inputStream().use(::load)
            }

            exampleKeystoreFile.exists() -> {
                exampleKeystoreFile.inputStream().use(::load)
                println("Warning: Using example apikeys.properties file with dummy values")
            }

            else -> {
                throw GradleException("Neither apikeys.properties nor apikeys.properties.example found!")
            }
        }
    }

// Base URL of the merchant backend the demo app calls for auth params, saved payment methods and
// purchases. Change it to your own backend host; see "Demo backend" in
// docs/guides/testing-guide.md.
val demoBackendUrl = "https://checkout.spreedly-demo.app"
val backendBasicAuthUser = apiKeys.getProperty("backendBasicAuthUser") ?: ""
val backendBasicAuthPassword = apiKeys.getProperty("backendBasicAuthPassword") ?: ""

// Canonical Spreedly-hosted sample URL (only line allowed to embed the full host in app/build.gradle.kts).
val spreedlyHostedSampleDemoBackendCanonicalUrl = "https://" + "checkout." + "spreedly-demo.app"

fun isSpreedlyHostedSampleDemoBackend(url: String): Boolean {
    val configured = url.trim().trimEnd('/')
    return configured.equals(spreedlyHostedSampleDemoBackendCanonicalUrl.trim().trimEnd('/'), ignoreCase = true)
}

val spreedlyOmitRedirectUrlRaw =
    (
        project.findProperty("SPREEDLY_OMIT_REDIRECT_URL") as String?
            ?: apiKeys.getProperty("spreedlyOmitRedirectUrl")
            ?: if (isSpreedlyHostedSampleDemoBackend(demoBackendUrl)) "true" else "false"
        ).toString()

fun buildConfigString(value: String): String = "\"${value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r")}\""

android {
    compileSdk = 36

    flavorDimensions += "contentType"
    productFlavors {
        create("development") {
            dimension = "contentType"
            applicationIdSuffix = ".dev"
        }
        create("prod") {
            dimension = "contentType"
        }
    }
    namespace = "com.spreedly.app"

    lint {
        checkReleaseBuilds = false
        ignoreTestSources = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        val properties = apiKeys
        minSdk = 26
        targetSdk = 35

        applicationId = "com.spreedly.app"
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val token = properties.getProperty("token") ?: ""
        val nonce = properties.getProperty("nonce") ?: ""
        val timestamp = properties.getProperty("timestamp") ?: ""
        val certificateToken = properties.getProperty("certificateToken") ?: ""
        val signature = properties.getProperty("signature") ?: ""
        val environmentKey = properties.getProperty("environmentKey") ?: ""
        val forterSiteId = properties.getProperty("forterSiteId") ?: ""
        val stripePublishableKey = properties.getProperty("stripePublishableKey") ?: ""
        if (demoBackendUrl.isBlank()) {
            println("Warning: demoBackendUrl is not set in app/build.gradle.kts; demo backend calls will fail")
        }

        buildConfigField("String", "TOKEN", buildConfigString(token))
        buildConfigField("String", "NONCE", buildConfigString(nonce))
        buildConfigField("String", "TIMESTAMP", buildConfigString(timestamp))
        buildConfigField("String", "CERTIFICATE_TOKEN", buildConfigString(certificateToken))
        buildConfigField("String", "SIGNATURE", buildConfigString(signature))
        buildConfigField("String", "ENVIRONMENT_KEY", buildConfigString(environmentKey))
        buildConfigField("String", "FORTER_SITE_ID", buildConfigString(forterSiteId))
        buildConfigField("String", "STRIPE_PUBLISHABLE_KEY", buildConfigString(stripePublishableKey))
        // Trimmed and slash-stripped once, in DemoBackend.validate() -- not here too.
        buildConfigField("String", "DEMO_BACKEND_URL", buildConfigString(demoBackendUrl))

        val enableJavaOffsitePayment =
            project.findProperty("enableJavaOffsitePayment")?.toString()?.toBooleanStrictOrNull() ?: false
        buildConfigField("boolean", "ENABLE_JAVA_OFFSITE_PAYMENT", enableJavaOffsitePayment.toString())
        buildConfigField(
            "String",
            "SPREEDLY_OMIT_REDIRECT_URL",
            buildConfigString(spreedlyOmitRedirectUrlRaw),
        )
        buildConfigField(
            "boolean",
            "SPREEDLY_HOSTED_SAMPLE_REDIRECT_OMIT_ELIGIBLE",
            isSpreedlyHostedSampleDemoBackend(demoBackendUrl).toString(),
        )

    }

    buildTypes {
        debug {
            // Sample-backend Basic auth is compiled only into debug APKs and sent only on HTTPS to
            // demoBackendUrl (never on plain-HTTP local hosts). Release builds never embed the
            // staging gate password (Firebase release drops still ship without it).
            buildConfigField("String", "BACKEND_BASIC_AUTH_USER", buildConfigString(backendBasicAuthUser))
            buildConfigField(
                "String",
                "BACKEND_BASIC_AUTH_PASSWORD",
                buildConfigString(backendBasicAuthPassword),
            )
        }
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("String", "BACKEND_BASIC_AUTH_USER", "\"\"")
            buildConfigField("String", "BACKEND_BASIC_AUTH_PASSWORD", "\"\"")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/LICENSE.md"
            excludes += "META-INF/LICENSE-notice.md"
            excludes += "META-INF/NOTICE.md"
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // ✅ Use paymentsheet which includes payments-core and hosted-fields
    implementation("com.spreedly:checkout-paymentsheet:1.6.0")
    implementation("com.spreedly:checkout-braintree-apm:1.6.0")
    implementation("com.spreedly:checkout-stripe-apm:1.6.0")
    implementation("com.spreedly:checkout-stripe-radar:1.6.0")
    implementation("com.spreedly:checkout-threeds:1.6.0")
    implementation("com.spreedly:checkout-clicktopay:1.6.0")
    implementation("com.spreedly:checkout-googlepay:1.6.0")

    implementation(libs.kotlinx.serialization.json)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.bundles.compose)
    implementation(libs.bundles.compose.ui.test)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)

    // For traditional XML layouts
    implementation(libs.androidx.cardview)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.material)

    implementation(libs.androidx.browser)
    implementation(libs.ktor.client.okhttp)

    // Testing dependencies
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.robolectric)
    testImplementation(libs.ktor.client.mock)

    // Android Test dependencies for integration tests
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.mockk.android)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.activity.compose)
    androidTestImplementation(libs.hilt.android.testing)

    // AndroidX test dependencies
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
