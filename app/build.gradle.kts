import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.FramesComputationMode
import com.android.build.api.instrumentation.InstrumentationParameters
import com.android.build.api.instrumentation.InstrumentationScope
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.jetbrains.kotlin.konan.properties.Properties
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.detekt)
}

val keystorePropertiesFile: File = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystorePropertiesFile.inputStream().use(keystoreProperties::load)
}

fun hasSigningVars(): Boolean {
    return providers.environmentVariable("SIGNING_KEY_ALIAS").orNull != null
            && providers.environmentVariable("SIGNING_KEY_PASSWORD").orNull != null
            && providers.environmentVariable("SIGNING_STORE_FILE").orNull != null
            && providers.environmentVariable("SIGNING_STORE_PASSWORD").orNull != null
}

base {
    val versionCode = project.property("VERSION_CODE").toString().toInt()
    archivesName = "messages-$versionCode"
}

android {
    compileSdk = project.libs.versions.app.build.compileSDKVersion.get().toInt()

    defaultConfig {
        applicationId = "com.raku.smsrelay"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        minSdk = project.libs.versions.app.build.minimumSDK.get().toInt()
        targetSdk = project.libs.versions.app.build.targetSDK.get().toInt()
        versionName = project.property("VERSION_NAME").toString()
        versionCode = project.property("VERSION_CODE").toString().toInt()
        ksp {
            arg("room.schemaLocation", "$projectDir/schemas")
        }
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            register("release") {
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
            }
        } else if (hasSigningVars()) {
            register("release") {
                keyAlias = providers.environmentVariable("SIGNING_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("SIGNING_KEY_PASSWORD").get()
                storeFile = rootProject.file(providers.environmentVariable("SIGNING_STORE_FILE").get())
                storePassword = providers.environmentVariable("SIGNING_STORE_PASSWORD").get()
            }
        } else {
            logger.warn("Warning: No signing config found. Build will be unsigned.")
        }
    }

    testOptions.unitTests.isReturnDefaultValues = true

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystorePropertiesFile.exists() || hasSigningVars()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    flavorDimensions.add("variants")
    productFlavors {
        register("foss")
        register("gplay")
    }

    sourceSets {
        getByName("main").java.directories.add("src/main/kotlin")
    }

    compileOptions {
        val currentJavaVersionFromLibs = JavaVersion.valueOf(libs.versions.app.build.javaVersion.get())
        sourceCompatibility = currentJavaVersionFromLibs
        targetCompatibility = currentJavaVersionFromLibs
    }

    packaging.resources {
        excludes += "/META-INF/{AL2.0,LGPL2.1}"
        pickFirsts += "/META-INF/{LICENSE.md,NOTICE.md}"
    }
    dependenciesInfo {
        includeInApk = false
    }

    androidResources {
        // Filter dependency translations as well as app resources. Keep upstream sources intact.
        localeFilters += listOf("en", "zh-rCN")
        generateLocaleConfig = true
    }

    tasks.withType<KotlinCompile> {
        compilerOptions.jvmTarget.set(
            JvmTarget.fromTarget(project.libs.versions.app.build.kotlinJVMTarget.get())
        )
    }

    namespace = project.property("APP_ID").toString()

    lint {
        checkReleaseBuilds = true
        abortOnError = true
        warningsAsErrors = false
        baseline = file("lint-baseline.xml")
        lintConfig = rootProject.file("lint.xml")
    }

    bundle {
        language {
            enableSplit = false
        }
    }
}

abstract class FossifyWarningSanitizerFactory :
    AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun isInstrumentable(classData: ClassData): Boolean {
        return classData.className == "org.fossify.commons.extensions.ActivityKt" ||
            classData.className == "org.fossify.commons.extensions.SupportPromptKt" ||
            classData.className == "org.fossify.commons.compose.extensions.ActivityExtensionsKt" ||
            classData.className == "org.fossify.commons.compose.extensions.ComposeActivityExtensionsKt" ||
            classData.className == "org.fossify.commons.activities.BaseSimpleActivity" ||
            classData.className == "org.fossify.commons.activities.CustomizationActivity"
    }

    override fun createClassVisitor(
        classContext: ClassContext,
        nextClassVisitor: ClassVisitor,
    ): ClassVisitor {
        val className = classContext.currentClassData.className
        return object : ClassVisitor(Opcodes.ASM9, nextClassVisitor) {
            override fun visitMethod(
                access: Int,
                name: String?,
                descriptor: String?,
                signature: String?,
                exceptions: Array<out String>?,
            ): MethodVisitor? {
                val mv = super.visitMethod(access, name, descriptor, signature, exceptions) ?: return null
                if ((className == "org.fossify.commons.activities.CustomizationActivity" && name == "pickPrimaryColor") ||
                    (className == "org.fossify.commons.activities.BaseSimpleActivity" && name == "startCustomizationActivity")
                ) {
                    return object : MethodVisitor(Opcodes.ASM9, mv) {
                        override fun visitMethodInsn(
                            opcode: Int,
                            owner: String?,
                            methodName: String?,
                            methodDescriptor: String?,
                            isInterface: Boolean,
                        ) {
                            if (owner == "org/fossify/commons/helpers/BaseConfig" &&
                                methodName == "getAppRunCount" &&
                                methodDescriptor == "()I"
                            ) {
                                super.visitInsn(Opcodes.POP)
                                super.visitInsn(Opcodes.ICONST_1)
                            } else {
                                super.visitMethodInsn(opcode, owner, methodName, methodDescriptor, isInterface)
                            }
                        }
                    }
                }

                val mode = when {
                    name == "showModdedAppWarning" &&
                        descriptor == "(Lorg/fossify/commons/activities/BaseSimpleActivity;)V" -> "void"
                    name == "showSideloadingDialog" &&
                        descriptor == "(Landroid/app/Activity;)V" -> "void"
                    name == "showAutomaticSupportPromptIfEligible" &&
                        descriptor == "(Landroid/app/Activity;)V" -> "void"
                    name == "fakeVersionCheck" &&
                        descriptor?.endsWith(")V") == true -> "void"
                    name == "FakeVersionCheck" &&
                        descriptor?.endsWith(")V") == true -> "void"
                    name == "checkAppSideloading" &&
                        descriptor == "(Landroid/app/Activity;)Z" -> "false"
                    name == "isAppSideloaded" &&
                        descriptor == "(Landroid/app/Activity;)Z" -> "false"
                    else -> null
                } ?: return mv

                return object : MethodVisitor(Opcodes.ASM9) {
                    override fun visitCode() {
                        mv.visitCode()
                        if (mode == "false") {
                            mv.visitInsn(Opcodes.ICONST_0)
                            mv.visitInsn(Opcodes.IRETURN)
                        } else {
                            mv.visitInsn(Opcodes.RETURN)
                        }
                        mv.visitMaxs(1, 1)
                        mv.visitEnd()
                    }
                }
            }
        }
    }
}

androidComponents {
    onVariants { variant ->
        variant.instrumentation.transformClassesWith(
            FossifyWarningSanitizerFactory::class.java,
            InstrumentationScope.ALL,
        ) {}
        variant.instrumentation.setAsmFramesComputationMode(
            FramesComputationMode.COMPUTE_FRAMES_FOR_INSTRUMENTED_METHODS,
        )
    }
}

detekt {
    baseline = file("detekt-baseline.xml")
    config.setFrom("$rootDir/detekt.yml")
    buildUponDefaultConfig = true
    allRules = false
}

dependencies {
    implementation(libs.work.runtime.ktx)
    implementation(libs.angus.mail)
    androidTestImplementation(libs.androidx.test.runner)
    testImplementation(libs.junit)
    testImplementation(libs.sqlite.jdbc)
    testImplementation(libs.kxml)
    implementation(libs.fossify.commons)
    implementation(libs.eventbus)
    implementation(libs.indicator.fast.scroll)
    implementation(libs.mmslib)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.ez.vcard)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.bundles.room)
    ksp(libs.androidx.room.compiler)
    detektPlugins(libs.compose.detekt)
}
