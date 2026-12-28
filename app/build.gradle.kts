import java.util.Properties

plugins {
    id("com.android.application")
}

// Valeurs locales, non versionnées (voir TELEGRAM_SETUP.md).
// AGP ne charge pas les clés de local.properties comme propriétés Gradle : on lit le fichier
// uniquement s'il existe, avec des valeurs par défaut pour ne jamais faire planter Gradle.
val localFile = rootProject.file("local.properties")
val localProperties = Properties()
if (localFile.exists()) {
    runCatching { localFile.inputStream().use { localProperties.load(it) } }
}
val telegramBotToken = (localProperties.getProperty("telegram.botToken") ?: "REMPLACER_PAR_TOKEN")
    .replace("\\", "\\\\").replace("\"", "\\\"")
val telegramChatId = (localProperties.getProperty("telegram.chatId") ?: "0").toLongOrNull() ?: 0L

android {
    namespace = "com.officine.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.officine.app"
        // Android 9 (Pie) au minimum : le Galaxy J4+ de la pharmacie.
        // La cible reste récente, sinon Play Protect avertit à l'installation.
        minSdk = 28
        targetSdk = 35
        versionCode = 6
        versionName = "1.5"
        // Adresse du fichier version.json, définie dans gradle.properties
        buildConfigField("String", "UPDATE_URL", "\"${providers.gradleProperty("updateUrl").getOrElse("")}\"")
        buildConfigField("String", "TELEGRAM_BOT_TOKEN", "\"$telegramBotToken\"")
        buildConfigField("long", "TELEGRAM_CHAT_ID", "${telegramChatId}L")
    }

    buildFeatures { buildConfig = true }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signée avec la clé de debug pour pouvoir l'installer directement.
            // Voir README pour créer une vraie clé avant de distribuer.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Aucune bibliothèque externe : uniquement le SDK Android et la stdlib Kotlin.
