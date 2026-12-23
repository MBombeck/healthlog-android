package dev.healthlog.android.stores

import android.content.Context
import dev.healthlog.android.services.OidcAuthenticating
import dev.healthlog.android.services.OidcWebAuthenticationSessionDriver
import dev.healthlog.android.services.SystemWebAuthenticationSessionFactory

/** The one driver for both sign-ins through the browser. */
fun webAuthenticationDriver(context: Context): OidcAuthenticating =
    OidcWebAuthenticationSessionDriver(SystemWebAuthenticationSessionFactory(context))
