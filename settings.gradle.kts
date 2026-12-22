pluginManagement {
	repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
	repositories { google(); mavenCentral() }
}
rootProject.name = "PithGallery"
include(":app", ":player")
includeBuild("../PithLib")
