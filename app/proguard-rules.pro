# Credential Manager finds its Google Play services provider by reflection
# (Google sign-in, auth/SocialSignIn.kt).
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
