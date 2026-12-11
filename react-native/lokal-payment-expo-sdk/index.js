const { requireNativeModule } = require('expo');

const { bridgeJsonText } = require('@lokal-dev/react-native-core');

// An app built without the package's native module fails here, saying how that happens.
function loadNativeModule() {
  try {
    return requireNativeModule('LokalPayment');
  } catch (error) {
    throw new Error(
      "@lokal-dev/react-native-payment: its native module LokalPayment isn't in this build of the app. "
        + 'The package has native code, so it needs a build of the app made after it was installed '
        + "(npx expo prebuild, then a native build), and can't run in Expo Go. "
        + 'On iOS, check that pod install lists LokalReactNativePayment. '
        + `(${error instanceof Error ? error.message : String(error)})`,
    );
  }
}

const nativeModule = loadNativeModule();

// Backend JSON crosses to native as text (Core's bridgeJsonText): Expo's Android converter rejects
// a null nested inside an object, and text keeps the payload exactly as the backend sent it.
const LokalPayment = {
  pay(order) {
    return nativeModule.pay(bridgeJsonText(order));
  },

  gatewayStatus() {
    return nativeModule.gatewayStatus();
  },

  installedUpiApps() {
    return nativeModule.installedUpiApps();
  },

  juspayConfigure(initPayload, tenantId = null) {
    return nativeModule.juspayConfigure(bridgeJsonText(initPayload), tenantId);
  },

  // The package has one event, so there is no event name to give.
  addListener(listener) {
    if (typeof listener !== 'function') {
      throw new TypeError('addListener takes one argument, the payment-event callback.');
    }
    return nativeModule.addListener('onPaymentEvent', listener);
  },
};

// What Kotlin's List<UpiApp>.toJsonArray() gives a Kotlin app: the same apps with the backend's keys (UpiApp's
// @SerialName in the Kotlin SDK), which are also the keys of an entry in the UPI intent gateway's allowed_apps.
const UpiApp = {
  toJsonArray(apps) {
    return apps.map((app) => ({
      display_name: app.displayName,
      package_name: app.packageName,
      url_scheme: app.urlScheme,
      supports: [...app.supports],
    }));
  },
};

module.exports = { LokalPayment, UpiApp };
