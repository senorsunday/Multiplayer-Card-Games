plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.kover)
}

// `./gradlew koverHtmlReport` merges the JVM test coverage of :core and :app into build/reports/kover.
dependencies {
    kover(project(":core"))
    kover(project(":app"))
}

// Supply-chain guard: fail fast if known RCE-prone server Java libraries
// ever sneak into any module's transitive dependency graph.
subprojects {
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            val banned = setOf(
                "org.apache.logging.log4j:log4j-core",
                "org.springframework:spring-beans",
                "org.springframework:spring-core",
                "org.apache.commons:commons-text"
            )
            val coord = "${requested.group}:${requested.name}"
            if (coord in banned) {
                throw GradleException("Blocked prohibited Java dependency $coord (CVE policy)")
            }
        }
    }
}
