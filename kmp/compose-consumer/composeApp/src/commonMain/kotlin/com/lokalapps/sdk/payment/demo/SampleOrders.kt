package com.lokalapps.sdk.payment.demo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

// The shape of a Juspay init payload, with made-up values. A real host gets
// this from its own backend bootstrap call, not a constant.
internal val SAMPLE_JUSPAY_INIT_PAYLOAD = Json.parseToJsonElement(
    """
    {
      "requestId": "00000000-0000-4000-8000-000000000001",
      "service": "in.juspay.hyperpay",
      "payload": {
        "action": "initiate",
        "clientId": "your-juspay-client-id",
        "customerId": "demo-customer-001",
        "customerPhone": "9999999999",
        "environment": "sandbox",
        "merchantId": "your-juspay-client-id"
      },
      "currTime": "2026-07-08T11:43:54Z"
    }
    """.trimIndent(),
).jsonObject

// The shape of a create-order response, with made-up values. In a production
// host this JSON comes from the app's own backend create-order call — the
// SDK never makes that call itself; it only consumes the response. Paste a
// real one in the demo's editor to run a payment.
internal val SAMPLE_CREATE_ORDER_RESPONSE = """
    {
      "payment_order_id": "LKL-RZP-183452",
      "gateway_checkout": "razorpay_checkout",
      "gateway_checkout_config": {
        "razorpay_key": "rzp_test_REPLACE_WITH_YOUR_KEY",
        "data": {
          "name": "Demo Store",
          "order_id": "order_DEMO0000000001",
          "currency": "INR",
          "amount": 19900,
          "readonly": { "contact": true },
          "prefill": { "contact": "1111111111" },
          "method": { "card": false, "upi": true, "netbanking": true, "wallet": true, "emi": false, "paylater": false },
          "theme": { "color": "#D32F2F" },
          "KEY_ID": "rzp_test_REPLACE_WITH_YOUR_KEY"
        }
      },
      "metadata": {
        "source": "demo_checkout_screen",
        "order_ref": "LKL-RZP-183452"
      }
    }
""".trimIndent()

// Razorpay Custom UI fixture with a placeholder key and order. Paste an order
// created by your own test account in the demo editor to run a sandbox flow.
internal val SAMPLE_UPI_INTENT_CREATE_ORDER_RESPONSE = """
{
  "payment_order_id": "LKL-RZPUPI-3299386",
  "gateway_checkout": "razorpay_custom_ui",
  "gateway_checkout_config": {
    "razorpay_key": "rzp_test_REPLACE_WITH_YOUR_KEY",
    "data": {
      "order_id": "order_DEMO0000000001",
      "currency": "INR",
      "amount": 19900,
      "contact": "1233214422",
      "upi_app_package_name": "com.phonepe.app",
      "method": "upi",
      "email": "someone@example.com",
      "_[flow]": "intent"
    }
  },
  "metadata": {
    "source": "demo_checkout_screen",
    "order_ref": "LKL-RZPUPI-3299386"
  }
}
""".trimIndent()

// Generic UPI-intent gateway ("upi_intent"). gateway_checkout_config carries the
// ready-to-launch upi:// deep link the backend built (here a made-up UPI AutoPay
// mandate URL); the SDK launches it opaquely and emits Pending — the host then
// resolves the real outcome via its own backend. txn_ref is omitted on purpose
// to exercise the SDK's fallback of reading `tr` out of the URL.
//
// allowed_apps is the backend-curated allow-list: the in-SDK chooser shows only
// these apps if installed (Android matches package_name, iOS matches url_scheme)
// and fails with no_upi_app if none are. Drop the field (or send []) to offer
// every installed UPI app instead.
//
// display_name is the label the chooser shows for the app. Leave it out and the
// chooser shows the device's own label for that app.
//
// logo_url is the app icon the chooser renders. When present both platforms load
// it; when absent (or the fetch fails) Android falls back to the OS launcher
// icon and iOS to a monogram letter. The URLs below are throwaway placeholders
// that just prove the remote-load path — a real backend sends actual app logos.
//
// url_scheme takes two forms. The short one ("phonepe") only names the app and
// the SDK opens it with its own link shape. The long one is the start of the
// app's own link, as "Scan UPI apps" reports it on iOS: it replaces the upi://
// of intent_url, so "credpay://upi/" opens credpay://upi/mandate?… here. Edit
// it in the console to try another link shape for an app on a device. Android
// ignores it.
internal val SAMPLE_GENERIC_UPI_INTENT_CREATE_ORDER_RESPONSE = """
{
  "payment_order_id": "LKL-UPI-DEMO0000000001",
  "gateway_checkout": "upi_intent",
  "gateway_checkout_config": {
    "intent_url": "upi://mandate?pa=demo.merchant@examplebank&pn=Demo%20Merchant&mn=Create+Mandate&tid=DEMO00000000000000000000000000001&validitystart=01012027&validityend=01012037&fam=2.00&am=199.00&amrule=MAX&recur=ASPRESENTED&tr=DEMO0000000001&url=&cu=INR&mc=0000&tn=Demo%20Mandate&orgid=000000&mode=04&purpose=14&txnType=CREATE&rev=Y&block=N",
    "allowed_apps": [
      { "display_name": "PhonePe", "package_name": "com.phonepe.app", "url_scheme": "phonepe", "logo_url": "https://placehold.co/96x96/5f259f/ffffff/png?text=PP" },
      { "display_name": "Google Pay", "package_name": "com.google.android.apps.nbu.paisa.user", "url_scheme": "tez"},
      { "display_name": "Paytm", "package_name": "net.one97.paytm", "url_scheme": "paytmmp", "logo_url": "https://placehold.co/96x96/00baf2/ffffff/png?text=Paytm" },
      { "display_name": "CRED", "package_name": "com.dreamplug.androidapp", "url_scheme": "credpay://upi/" }
    ]
  },
  "metadata": {
    "source": "demo_checkout_screen",
    "order_ref": "LKL-UPI-DEMO0000000001"
  }
}
""".trimIndent()

// Structurally valid Juspay sandbox fixture with no committed bearer token.
// Paste a fresh create-order response from the backend before exercising a
// real process() call; Juspay clientAuthToken values expire quickly.
internal val SAMPLE_JUSPAY_CREATE_ORDER_RESPONSE = """
    {
      "payment_order_id": "LKL-JUSPAY-demo-order-0001",
      "gateway_checkout": "juspay",
      "gateway_checkout_config": {
        "generated_order_id": "demo-order-0001",
        "sdk_payload": {
          "requestId": "00000000000040008000000000000002",
          "service": "in.juspay.hyperpay",
          "payload": {
            "clientId": "your-juspay-client-id",
            "customerId": "demo-customer-001",
            "orderId": "demo-order-0001",
            "returnUrl": "",
            "currency": "INR",
            "customerEmail": "",
            "customerPhone": "9999999999",
            "service": "in.juspay.hyperpay",
            "description": "demo",
            "environment": "sandbox",
            "merchantId": "your-juspay-client-id",
            "amount": "199",
            "clientAuthTokenExpiry": "1970-01-01T00:00:00Z",
            "clientAuthToken": "DEMO_REPLACE_WITH_FRESH_SANDBOX_TOKEN",
            "action": "paymentPage",
            "udf1": "demo-udf",
            "collectAvsInfo": false
          },
          "currTime": "2026-07-08T12:12:15Z",
          "xRoutingId": "demo-customer-001"
        }
      },
      "metadata": {
        "source": "demo_checkout_screen",
        "order_ref": "LKL-JUSPAY-demo-order-0001"
      }
    }
""".trimIndent()

// Illustrative only (gateway "native_iap"): product_id has to be a real App
// Store Connect in-app-purchase product identifier to actually purchase
// anything — this placeholder will resolve to "Product not found" against a
// real StoreKit call. app_account_token is a made-up UUID — a real host's
// backend generates a fresh one per order, not a constant.
internal val SAMPLE_NATIVE_IAP_CREATE_ORDER_RESPONSE = """
{
  "payment_order_id": "LKL-IAP-DEMO0001",
  "gateway_checkout": "native_iap",
  "gateway_checkout_config": {
    "product_id": "com.lokalapps.sdk.payment.demo.tier1",
    "app_account_token": "00000000-0000-4000-8000-000000000003"
  },
  "metadata": {
    "source": "demo_checkout_screen",
    "order_ref": "LKL-IAP-DEMO0001"
  }
}
""".trimIndent()

// Hosted web-checkout gateway ("web_checkout"). gateway_checkout_config carries the
// fully-built hosted-gateway URL the backend assembled (checkoutUrl-encoding +
// provider baked in); the SDK opens it in a WebView and maps the page's reported
// event to PaymentResult. The gateway_url below is a PLACEHOLDER on example.com —
// paste a real hosted-checkout URL from the backend to load a payment page. As-is
// the page doesn't load, so the flow only exercises the WebView presentation and
// how a failed load is reported.
internal val SAMPLE_WEB_CHECKOUT_CREATE_ORDER_RESPONSE = """
{
  "payment_order_id": "LKL-WEB-DEMO0001",
  "gateway_checkout": "web_checkout",
  "gateway_checkout_config": {
    "gateway_url": "https://checkout.example.com/?checkoutUrl=https%3A%2F%2Fprovider.example.com%2Fsession%2Fdemo-session&provider=demo"
  },
  "metadata": {
    "source": "demo_checkout_screen",
    "order_ref": "LKL-WEB-DEMO0001"
  }
}
""".trimIndent()
