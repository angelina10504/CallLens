// Top-level build file. Plugins are declared here with `apply false` so that the
// versions are resolved once for the whole build; the :app module then applies them.
plugins {
    alias(libs.plugins.android.application) apply false
    // NOTE: there is deliberately no `org.jetbrains.kotlin.android` here. AGP 9 has
    // built-in Kotlin support and registers the `kotlin` extension itself — applying the
    // standalone Kotlin Android plugin as well fails with
    // "Cannot add extension with name 'kotlin'".
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}
