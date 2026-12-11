package com.lokalapps.sdk.payment.host

import com.lokalapps.sdk.core.buildtools.LokalSdkHostExtension
import org.gradle.api.Action
import org.gradle.api.plugins.ExtensionAware

/** The name of Payment's block inside Core's `lokalSdkHost { }`; `PaymentHostAdapter` nests it under this name. */
const val PAYMENT_EXTENSION_NAME = "payment"

/**
 * Payment's block on Core's host extension, for build scripts that get no generated accessor: a host that applies
 * Core's host plugin by id from its buildscript classpath (the React Native KMP host) writes
 * `the<LokalSdkHostExtension>().payment { gateways = … }`. A host that applies Core's plugin in a `plugins { }`
 * block has the generated `lokalSdkHost { payment { } }` accessor and needs neither this nor an import.
 */
fun LokalSdkHostExtension.payment(configure: Action<LokalPaymentSdkExtension>) =
    (this as ExtensionAware).extensions.configure(PAYMENT_EXTENSION_NAME, configure)
