import com.android.build.api.instrumentation.*
import java.util.Properties
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val keys = Properties().apply {
    val f = rootProject.file("keystore/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

/**
 * The call library has a setting for changing the mic's sound before it's sent, but this version never uses it.
 * This adds the missing call, and sends every use of the mic and speakers through talk/Tap.kt, so muting, game
 * sound and the test bots work.
 */
abstract class MicTap : AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun isInstrumentable(classData: ClassData) = classData.className.removePrefix("org.webrtc.audio.") in setOf("WebRtcAudioRecord", "WebRtcAudioRecord\$AudioRecordThread", "WebRtcAudioTrack", "WebRtcAudioTrack\$AudioTrackThread")
    override fun createClassVisitor(classContext: ClassContext, nextClassVisitor: ClassVisitor): ClassVisitor {
        val self = classContext.currentClassData.className.replace('.', '/'); val main = self.substringBefore('$')
        val tap = "app/questline/talk/Tap"; val rec = "android/media/AudioRecord"; val trk = "android/media/AudioTrack"
        val swap = mapOf("$rec.startRecording" to "recStart", "$rec.getRecordingState" to "recState", "$rec.stop" to "recStop", "$rec.read" to "recRead", "$trk.play" to "trkPlay", "$trk.getPlayState" to "trkState", "$trk.stop" to "trkStop", "$trk.write" to "trkWrite")
        return object : ClassVisitor(Opcodes.ASM9, nextClassVisitor) {
            override fun visitMethod(access: Int, name: String, desc: String, sig: String?, ex: Array<out String>?): MethodVisitor {
                val next = super.visitMethod(access, name, desc, sig, ex); if (access and Opcodes.ACC_STATIC != 0) return next
                return object : MethodVisitor(Opcodes.ASM9, next) {
                    private fun who() { super.visitVarInsn(Opcodes.ALOAD, 0); if (self != main) super.visitFieldInsn(Opcodes.GETFIELD, self, "this\$0", "L$main;") }
                    private fun field(f: String, type: String) { who(); super.visitFieldInsn(Opcodes.GETFIELD, main, f, type) }
                    override fun visitMethodInsn(op: Int, owner: String, n: String, d: String, itf: Boolean) {
                        if (n == "nativeDataIsRecorded" && self != main) { who(); field("audioRecord", "L$rec;"); field("byteBuffer", "Ljava/nio/ByteBuffer;"); super.visitMethodInsn(Opcodes.INVOKESTATIC, tap, "recorded", "(Ljava/lang/Object;L$rec;Ljava/nio/ByteBuffer;)V", false) }
                        val to = swap["$owner.$n"].takeIf { op == Opcodes.INVOKEVIRTUAL }
                        if (to != null) { who(); super.visitMethodInsn(Opcodes.INVOKESTATIC, tap, to, "(L$owner;" + d.drop(1).replace(")", "Ljava/lang/Object;)"), false) } else super.visitMethodInsn(op, owner, n, d, itf)
                    }
                    override fun visitMaxs(s: Int, l: Int) = super.visitMaxs(s + 4, l)
                }
            }
        }
    }
}
androidComponents { onVariants { v -> v.instrumentation.transformClassesWith(MicTap::class.java, InstrumentationScope.ALL) {}; v.instrumentation.setAsmFramesComputationMode(FramesComputationMode.COPY_FRAMES) } }

android {
    namespace = "app.questline"
    compileSdk = 34
    defaultConfig {
        applicationId = "app.questline"
        minSdk = 31
        targetSdk = 33   // 33 is what lets the app ask for notifications itself
        versionCode = 271
        versionName = "2.7.1"
        manifestPlaceholders["testing"] = "false"
    }
    signingConfigs {
        create("release") {
            if (keys.isNotEmpty()) {
                storeFile = rootProject.file("keystore/" + keys.getProperty("storeFile"))
                storePassword = keys.getProperty("storePassword")
                keyAlias = keys.getProperty("keyAlias")
                keyPassword = keys.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
            ndk { abiFilters += "arm64-v8a" }   // Quest 3 / 3S
        }
        // Same as release, plus x86_64 so it runs on a PC emulator.
        create("emulator") {
            initWith(getByName("release"))
            manifestPlaceholders["testing"] = "true"
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
    }
    // full: from the website, with the iPhone part. store: what the Meta Horizon Store allows.
    flavorDimensions += "shop"
    productFlavors {
        create("full") { dimension = "shop"; buildConfigField("boolean", "STORE", "false") }
        create("store") { dimension = "shop"; buildConfigField("boolean", "STORE", "true") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17"; freeCompilerArgs += "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi" }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources.excludes += setOf("META-INF/*.version", "META-INF/versions/**", "DebugProbesKt.bin") }
    lint { checkReleaseBuilds = false }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("io.getstream:stream-webrtc-android:1.3.8")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("androidx.media3:media3-transformer:1.4.1")
    implementation("androidx.media3:media3-effect:1.4.1")
    implementation("androidx.media3:media3-common:1.4.1")
    "fullImplementation"("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")
    implementation("com.meta.horizon.platform.sdk:core-kotlin:0.2.2")
    implementation("com.meta.horizon.platform.sdk:notifications-kotlin:0.2.2")
    testImplementation("junit:junit:4.13.2")
}
