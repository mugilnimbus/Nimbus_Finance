pluginManagement {
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id == "com.android.application" || requested.id.id == "com.android.library") {
                useModule("com.android.tools.build:gradle:${requested.version}")
            }
        }
    }
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven {
            name = "NimbusContract"
            url = uri(
                providers.gradleProperty("nimbusContractRepository").orNull
                    ?: System.getenv("NIMBUS_CONTRACT_REPOSITORY")
                    ?: file("../../.packages").absolutePath
            )
            require(url.scheme == "file") { "NimbusContract must be a local folder; no registry credentials are needed." }
        }
    }
}

rootProject.name = "NimbusFinanceAndroid"
include(":app")
