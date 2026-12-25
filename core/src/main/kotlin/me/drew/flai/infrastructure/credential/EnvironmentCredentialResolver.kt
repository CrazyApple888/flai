package me.drew.flai.infrastructure.credential

import me.drew.flai.domain.port.CredentialResolver

class EnvironmentCredentialResolver(
    private val environment: (String) -> String? = System::getenv,
) : CredentialResolver {

    override fun resolve(credentialId: String): String? {
        if (credentialId.isBlank()) {
            return null
        }
        val suffix = credentialId.uppercase().map { character ->
            if (character.isLetterOrDigit()) {
                character
            } else {
                '_'
            }
        }.joinToString("")
        return environment("FLAI_CREDENTIAL_$suffix")?.takeIf { it.isNotBlank() }
    }
}
