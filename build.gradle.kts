plugins {
    id("com.android.application") version "8.12.0" apply false
    id("org.jetbrains.kotlin.android") version "2.2.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.0" apply false
}

// Resolve the CLI tools only when someone requests their reports.
val detektCli by configurations.creating
val ktlintCli by configurations.creating {
    attributes.attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.SHADOWED))
}
dependencies {
    detektCli("io.gitlab.arturbosch.detekt:detekt-cli:1.23.8")
    ktlintCli("com.pinterest.ktlint:ktlint-cli:1.5.0")
}

tasks.register<JavaExec>("detekt") {
    group = "verification"
    classpath = detektCli
    mainClass.set("io.gitlab.arturbosch.detekt.cli.Main")
    args("--input", "app/src,benchmark/src", "--report", "html:build/reports/detekt.html")
}
tasks.register<JavaExec>("ktlint") {
    group = "verification"
    classpath = ktlintCli
    mainClass.set("com.pinterest.ktlint.Main")
    args("--reporter=plain,output=build/reports/ktlint.txt", "app/src/**/*.kt", "benchmark/src/**/*.kt")
}
