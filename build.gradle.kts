plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.intellij.platform")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    testImplementation("junit:junit:4.13.2")

    intellijPlatform {
        intellijIdea("2026.2.5")
        pluginVerifier()
    }
}

intellijPlatform {
    // No GUI forms and no @NotNull bytecode instrumentation are needed.
    instrumentCode = false

    pluginConfiguration {
        version = providers.gradleProperty("version")
        ideaVersion {
            // 2025.1 and newer; no upper bound, the plugin uses stable platform APIs only.
            sinceBuild = "251"
            untilBuild = provider { null }
        }
        changeNotes = """
            <p>0.1.1: Enter no longer presses Create in the New Server dialog; only a click creates a server.</p>
            <p>0.1.0: first release. Servers tool window, create, start, stop, reboot, rename, delete,
            copy IP and SSH command, balance in the status bar.</p>
        """.trimIndent()
    }

    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN")
    }

    pluginVerification {
        ides {
            recommended()
        }
    }
}
