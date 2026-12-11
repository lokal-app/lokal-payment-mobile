// Demo fixtures with made-up values: they show each order's shape and exercise
// the native bridges. A real sandbox run needs a fresh create-order response
// from the merchant backend, pasted into the console.
const RAZORPAY_TEST_ORDER = {
  payment_order_id: 'LKL-RZP-DEMO0001',
  gateway_checkout: 'razorpay_checkout',
  gateway_checkout_config: {
    razorpay_key: 'rzp_test_REPLACE_WITH_YOUR_KEY',
    data: {
      name: 'Demo Store', order_id: 'order_DEMO0000000001', currency: 'INR', amount: 200,
      readonly: { contact: true },
      method: { card: true, upi: true, netbanking: true, wallet: true, emi: true, paylater: true },
      prefill: { contact: '+919111111111', name: 'Test' },
      theme: { color: '#2854C5' },
    },
  },
  metadata: { source: 'expo_all_gateways_console', order_ref: 'LKL-RZP-DEMO0001' },
};

const JUSPAY_TEST_ORDER = {
  payment_order_id: '231',
  gateway_checkout: 'juspay',
  gateway_checkout_config: {
    generated_order_id: '231',
    sdk_payload: {
      requestId: '00000000000040008000000000000002',
      service: 'in.juspay.hyperpay',
      payload: {
        clientAuthToken: 'DEMO_REPLACE_WITH_FRESH_SANDBOX_TOKEN',
        service: 'in.juspay.hyperpay', environment: 'sandbox', action: 'paymentPage',
        notes: { service: 'demo' },
        merchantId: 'your-juspay-client-id', collectAvsInfo: false, orderId: '231', amount: '50',
        customerPhone: '8888888888', clientId: 'your-juspay-client-id',
        clientAuthTokenExpiry: '1970-01-01T00:00:00Z', currency: 'INR', customerId: '21',
      },
      currTime: '2026-11-17T12:26:03Z',
      xRoutingId: '21',
    },
  },
  metadata: { checkout_source: 'wallet_screen', package_id: 2, offer_id: null },
};

const RAZORPAY_CUSTOM_UI_TEST_ORDER = {
  payment_order_id: 'LKL-RZPUPI-3299386',
  gateway_checkout: 'razorpay_custom_ui',
  gateway_checkout_config: {
    razorpay_key: 'rzp_test_REPLACE_WITH_YOUR_KEY',
    data: {
      order_id: 'order_DEMO0000000001', currency: 'INR', amount: 200,
      contact: '1233214422', upi_app_package_name: 'com.phonepe.app', method: 'upi',
      email: 'someone@example.com', '_[flow]': 'intent',
    },
  },
  metadata: { source: 'expo_all_gateways_console', order_ref: 'LKL-RZPUPI-3299386' },
};

const UPI_INTENT_TEST_ORDER = {
  payment_order_id: 'LKL-UPI-DEMO0000000001',
  gateway_checkout: 'upi_intent',
  gateway_checkout_config: {
    intent_url: 'upi://mandate?mn=Autopay&ver=01&rev=Y&purpose=14&validityend=01012037&QRts=2027-01-01T00:00:00+05:30&QRexpire=2027-01-01T00:05:00+05:30&txnType=CREATE&am=299.00&validitystart=01012027&orgId=000000&mode=04&pa=demo.merchant@examplebank&cu=INR&amrule=MAX&fam=2.00&mc=0000&qrMedium=00&recur=ASPRESENTED&mg=ONLINE&share=Y&block=N&tr=DEMO0000000001&pn=Demo%20Merchant',
    allowed_apps: [
      { display_name: 'PhonePe', package_name: 'com.phonepe.app', url_scheme: 'phonepe', logo_url: 'https://placehold.co/96x96/5f259f/ffffff/png?text=PP' },
      { display_name: 'Google Pay', package_name: 'com.google.android.apps.nbu.paisa.user', url_scheme: 'tez' },
      { display_name: 'Paytm', package_name: 'net.one97.paytm', url_scheme: 'paytmmp', logo_url: 'https://placehold.co/96x96/00baf2/ffffff/png?text=Paytm' },
    ],
  },
  metadata: { source: 'expo_all_gateways_console', order_ref: 'LKL-UPI-DEMO0000000001' },
};

const WEB_CHECKOUT_TEST_ORDER = {
  payment_order_id: 'LKL-WEB-DEMO0001',
  gateway_checkout: 'web_checkout',
  gateway_checkout_config: {
    gateway_url: 'https://checkout.example.com/?checkoutUrl=https%3A%2F%2Fprovider.example.com%2Fsession%2Fdemo-session&provider=demo',
  },
  metadata: { source: 'expo_all_gateways_console', order_ref: 'LKL-WEB-DEMO0001' },
};

const NATIVE_IAP_TEST_ORDER = {
  payment_order_id: 'LKL-IAP-DEMO0001',
  gateway_checkout: 'native_iap',
  gateway_checkout_config: {
    product_id: 'com.lokalapps.sdk.payment.demo.tier1',
    app_account_token: '00000000-0000-4000-8000-000000000003',
  },
  metadata: { source: 'expo_all_gateways_console', order_ref: 'LKL-IAP-DEMO0001' },
};

const JUSPAY_CONFIGURE_DEFAULT_INPUT = {
  initPayload: {
    requestId: '00000000-0000-4000-8000-000000000001',
    service: 'in.juspay.hyperpay',
    payload: {
      action: 'initiate', clientId: 'your-juspay-client-id',
     environment: 'sandbox', merchantId: 'your-juspay-client-id',
    },
    currTime: '2026-07-08T11:43:54Z',
  },
  tenantId: null,
};

export const GATEWAYS = [
  {
    code: 'razorpay_checkout', mark: 'R', name: 'Razorpay Checkout', mode: 'Test checkout',
    description: 'Hosted Razorpay sheet with card, UPI, netbanking, wallet and EMI methods.',
    warning: 'The key and order are placeholders; paste a create-order response from your own test account.',
    action: 'Open checkout', order: RAZORPAY_TEST_ORDER,
  },
  {
    code: 'juspay', mark: 'J', name: 'Juspay HyperSDK', mode: 'Sandbox',
    description: 'Runs the selected Juspay payment page after its one-time SDK initialization.',
    warning: 'Needs a Juspay client ID when the app is built (JUSPAY_CLIENT_ID at prebuild); without one Juspay does not work. Before “Configure Juspay”, replace clientId and merchantId in the configure input with your own. Paste a fresh sandbox create-order response before payment; the token here is a placeholder.',
    action: 'Open Juspay', order: JUSPAY_TEST_ORDER,
  },
  {
    code: 'razorpay_custom_ui', mark: 'RU', name: 'Razorpay Custom UI', mode: 'Android · test key',
    description: 'Exercises the Android UPI-intent-style custom UI integration.',
    warning: 'The key and order are placeholders; paste an order from your own test account.',
    action: 'Test custom UI', order: RAZORPAY_CUSTOM_UI_TEST_ORDER,
  },
  {
    code: 'upi_intent', mark: 'U', name: 'UPI Intent', mode: 'Placeholder mandate',
    description: 'Opens the SDK app chooser with a made-up AutoPay mandate deep link.',
    warning: 'The mandate is made up; the target UPI app will reject it.',
    action: 'Choose UPI app', order: UPI_INTENT_TEST_ORDER,
  },
  {
    code: 'web_checkout', mark: 'W', name: 'Web Checkout', mode: 'Placeholder URL',
    description: 'Exercises the SDK WebView presentation and result callback pipeline.',
    warning: 'The URL is a placeholder and will not load; paste a hosted-checkout URL from your backend.',
    action: 'Open WebView', order: WEB_CHECKOUT_TEST_ORDER,
  },
  {
    code: 'native_iap', mark: 'I', name: 'Native IAP', mode: 'iOS · StoreKit 2',
    description: 'Calls the native in-app purchase gateway using a placeholder product identifier.',
    warning: 'The product is not registered in App Store Connect, so “Product not found” is expected.',
    action: 'Test StoreKit', order: NATIVE_IAP_TEST_ORDER,
  },
];

export const DEFAULT_JUSPAY_CONFIGURE_JSON = JSON.stringify(
  JUSPAY_CONFIGURE_DEFAULT_INPUT,
  null,
  2,
);

export const DEFAULT_PAYMENT_ORDER_JSON = Object.fromEntries(
  GATEWAYS.map((gateway) => [gateway.code, JSON.stringify(gateway.order, null, 2)]),
);

export const TERMINAL_EVENT_TYPES = new Set(['success', 'cancelled', 'failure', 'pending']);
