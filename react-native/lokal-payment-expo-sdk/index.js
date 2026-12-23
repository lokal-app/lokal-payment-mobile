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

  // What goes to the backend is made by Kotlin, in native code: the status report's toJson() and the UPI apps'
  // toJsonArray(). It crosses as text and is parsed here, so no key of it is written in this file.
  async gatewayStatusJson() {
    return JSON.parse(await nativeModule.gatewayStatusJson());
  },

  async installedUpiAppsJson() {
    return JSON.parse(await nativeModule.installedUpiAppsJson());
  },

  // The entry's name and what identifies it cross, and native code makes the Kotlin SDK's UpiApp of them, which
  // finds the icon. Its supported actions have no part in that and stay behind. Each property is read under
  // either key, so an entry of installedUpiApps() or of installedUpiAppsJson() can be passed.
  upiAppIcon(app) {
    return nativeModule.upiAppIcon(
      app?.displayName ?? app?.display_name ?? '',
      app?.packageName ?? app?.package_name ?? null,
      app?.urlScheme ?? app?.url_scheme ?? null,
    );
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

module.exports = { LokalPayment };
