import java.util.Properties

plugins {
	id("com.android.application")
}

val keystoreProperties = Properties().apply {
	val file = rootProject.file("local.properties")
	if (file.exists()) {
		file.inputStream().use { load(it) }
	}
}

android {
	namespace = "com.zariep.pithgallery"
	compileSdk = 37

	defaultConfig {
		applicationId = "com.zariep.pithgallery"
		minSdk = 21
		targetSdk = 37
		versionCode = 1
		versionName = "0.1.0"
	}

	// code and resources used by both apps
	sourceSets.named("main") {
		kotlin.directories.add("../common/src/main/kotlin")
		res.directories.add("../common/src/main/res")
	}

	flavorDimensions += "distribution"
	productFlavors {
		create("play") {
			dimension = "distribution"
			minSdk = 21
		}
	}

	signingConfigs {
		create("release") {
			storeFile = file("../my-release-key.jks")
			storePassword = (keystoreProperties["RELEASE_STORE_PASSWORD"] as? String)
				?: System.getenv("RELEASE_STORE_PASSWORD")
			keyAlias = (keystoreProperties["RELEASE_KEY_ALIAS"] as? String)
				?: System.getenv("RELEASE_KEY_ALIAS")
			keyPassword = (keystoreProperties["RELEASE_KEY_PASSWORD"] as? String)
				?: System.getenv("RELEASE_KEY_PASSWORD")
		}
	}
	buildTypes {
		release {
			isMinifyEnabled = true
			isShrinkResources = true
			proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
			signingConfig = signingConfigs.getByName("release")
		}
	}
	compileOptions {
		sourceCompatibility = JavaVersion.VERSION_17
		targetCompatibility = JavaVersion.VERSION_17
	}
}

kotlin { jvmToolchain(17) }

dependencies {
	implementation("com.zariep.pithlib:settings")
	implementation("com.zariep.pithlib:theme")
	implementation("com.zariep.pithlib:utils")
}
