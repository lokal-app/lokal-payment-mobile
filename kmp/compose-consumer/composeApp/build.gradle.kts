import com.lokalapps.sdk.payment.host.LokalGateway.*
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlinMultiplatformLibrary)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.jetbrains.compose)
    alias(libs.plugins.lokal.core.host)
}

val hostXcFrameworkName = "LokalPaymentSDKDemo"

// Juspay's build step downloads its assets by client id, and the id isn't kept in this repo. Juspay is in the build
// only when one is supplied as the `juspayClientId` Gradle property (see the README); without it the demo builds
// with Juspay left out, and its console says so.
val juspayIncluded = providers.gradleProperty("juspayClientId").orNull?.isNotBlank() == true

// The host, declared once for every Lokal SDK this module ships (Core's host plugin). The `payment { }`
// block comes from the Payment jar named in settings.gradle.kts: gateway selection, and nothing else.
lokalSdkHost {
    ios {
        xcFrameworkName = hostXcFrameworkName
        infoPlist = "../iosApp/iosApp/Info.plist"
        xcodeProject = "../iosApp/iosApp.xcodeproj"
    }
    payment {
        gateways = listOfNotNull(
            RAZORPAY_CHECKOUT,
            RAZORPAY_CUSTOM_UI,
            UPI_INTENT,
            NATIVE_IAP,
            JUSPAY.takeIf { juspayIncluded },
            WEB_CHECKOUT,
        )
    }
}

kotlin {
    androidLibrary {
        namespace = "com.lokalapps.sdk.payment.demo"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    val xcf = XCFramework(hostXcFrameworkName)
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = hostXcFrameworkName
            isStatic = true
            xcf.add(this)
        }
    }

    sourceSets {
        // The demo's one call into the Juspay module, in two variants: `available` when Juspay is in the build,
        // `unavailable` otherwise. The React Native package picks its optional bridge the same way.
        commonMain {
            kotlin.srcDir("src/optional/juspay/" + if (juspayIncluded) "available" else "unavailable")
        }
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.jetbrains.navigation3.ui)
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            // For decodeToImageBitmap(), which turns the PNG bytes of UpiApp.loadIconPng() into an image.
            implementation(compose.components.resources)
            implementation(libs.compose.ui.tooling.preview)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
        }
    }
}
