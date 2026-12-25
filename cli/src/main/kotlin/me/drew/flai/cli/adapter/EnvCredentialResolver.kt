package me.drew.flai.cli.adapter

import me.drew.flai.domain.port.CredentialResolver
import me.drew.flai.infrastructure.credential.EnvironmentCredentialResolver

class EnvCredentialResolver(env: (String) -> String? = System::getenv) : CredentialResolver by EnvironmentCredentialResolver(env)
