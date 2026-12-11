const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');

const options = require('./build/options');
const withLokalPayment = require('./build/withLokalPayment');

const sdkRoot = path.resolve(__dirname, '..');
const sdkPackage = require(path.join(sdkRoot, 'package.json'));
const read = (file) => fs.readFileSync(path.join(sdkRoot, file), 'utf8');

const CORE = '@lokal-dev/react-native-core';

// A config as Expo hands it to a plugin after @lokal-dev/react-native-core ran.
function configAfterCore() {
  return { name: 'app', slug: 'app', _internal: { pluginHistory: { [CORE]: { name: CORE, version: '0.0.1' } } } };
}

test('native SDK version comes from package metadata', () => {
  assert.equal(options.requireNativeSdkVersion({ lokalPaymentSdk: { nativeVersion: ' 1.2.3 ' } }), '1.2.3');
  assert.throws(() => options.requireNativeSdkVersion({}), /lokalPaymentSdk\.nativeVersion/);
  assert.equal(options.NATIVE_SDK_VERSION, sdkPackage.lokalPaymentSdk.nativeVersion);
});

test('gateway reader normalizes codes and checks only their shape', () => {
  assert.deepEqual(options.readGateways(['Juspay', ' razorpay_checkout', 'juspay']), ['juspay', 'razorpay_checkout']);
  assert.deepEqual(options.readGateways([]), []);
  assert.throws(() => options.readGateways('juspay'), /must be a list/);
  assert.throws(() => options.readGateways([1]), /gateways\[0\]/);
  assert.throws(() => options.readGateways(['razorpay-checkout']), /gateways\[0\]/);
});

test('Juspay client id is passed through as one line, or left absent', () => {
  assert.equal(options.readJuspayClientId(undefined), undefined);
  assert.equal(options.readJuspayClientId({}), undefined);
  assert.equal(options.readJuspayClientId({ clientId: 'merchant' }), 'merchant');
  assert.throws(() => options.readJuspayClientId({ clientId: 1 }), /must be a string/);
  assert.throws(() => options.readJuspayClientId({ clientId: 'a\nb' }), /single line/);
});

test('plugin adds Payment to the Kotlin project through Core, with app.json values as Gradle properties', () => {
  const config = withLokalPayment(configAfterCore(), {
    gateways: ['razorpay_checkout', 'juspay'],
    juspay: { clientId: 'merchant' },
  });
  assert.deepEqual(config._internal.lokalSdks, [
    {
      name: sdkPackage.name,
      gradlePlugin: { id: options.PAYMENT_GRADLE_PLUGIN, version: options.NATIVE_SDK_VERSION },
      properties: { lokalGateways: 'razorpay_checkout,juspay', juspayClientId: 'merchant' },
    },
  ]);
});

test('Juspay client id is left out of the properties when app.json has none', () => {
  const config = withLokalPayment(configAfterCore(), { gateways: ['razorpay_checkout'] });
  assert.deepEqual(config._internal.lokalSdks[0].properties, { lokalGateways: 'razorpay_checkout' });
});

test('plugin requires Core before it in app.json and runs once', () => {
  assert.throws(() => withLokalPayment({ name: 'app', slug: 'app' }, { gateways: [] }), new RegExp(CORE));
  const config = withLokalPayment(withLokalPayment(configAfterCore(), { gateways: ['juspay'] }), { gateways: ['juspay'] });
  assert.equal(config._internal.lokalSdks.length, 1);
});

test("the plugin writes nothing into the app's own Gradle files: Core names the settings plugin and applies the Android host", () => {
  const config = withLokalPayment(configAfterCore(), { gateways: ['juspay'] });
  const mods = Object.keys(config.mods?.android ?? {});
  for (const file of ['settingsGradle', 'appBuildGradle', 'projectBuildGradle']) assert.ok(!mods.includes(file), file);
  assert.doesNotMatch(fs.readdirSync(path.join(__dirname, 'build')).join(','), /android.js/);
});

test('the host snippet sets the DSL and adds the selected bridge variant; the native builds select nothing', () => {
  const snippet = read('kmp/lokal-sdk.gradle.kts');
  assert.match(snippet, /gradleProperty\("lokalGateways"\)/);
  // This package's folder comes from Core's `sdkPackageDir`, not from a property of Payment's own.
  assert.match(snippet, /= sdkPackageDir\.resolve\(/);
  assert.doesNotMatch(snippet, /lokalPaymentPackageDir/);
  assert.ok(snippet.includes("the<LokalSdkHostExtension>().payment {"));
  assert.match(snippet, /^import com\.lokalapps\.sdk\.payment\.host\.payment$/m);
  assert.doesNotMatch(snippet, /^configure<LokalPaymentSdkExtension>/m);
  assert.match(snippet, /kotlin\.srcDir\(optionalBridgeDir\(LokalGateway\.JUSPAY\)\)/);
  for (const variant of ['available', 'unavailable']) {
    assert.match(read(path.join('kmp/optional-bridges/juspay', variant, 'JuspayBridgeSupport.kt')), /fun bridgeConfigureJuspay\(initPayloadJson: String, tenantId: String\?\)/);
  }
  assert.doesNotMatch(read('kmp/optional-bridges/juspay/unavailable/JuspayBridgeSupport.kt'), /JuspaySdk/);
  const gradle = read('android/build.gradle');
  assert.match(gradle, /implementation project\(':lokal-dev-react-native-core'\)/);
  assert.doesNotMatch(gradle, /lokal-payment-kmp|lokalGateways|srcDirs/);
  const podspec = read('ios/LokalReactNativePayment.podspec');
  assert.match(podspec, /s\.dependency 'LokalReactNativeCore'/);
  assert.match(podspec, /LokalSdkKmp\.xcframework/);
  assert.doesNotMatch(podspec, /LokalPaymentSdkKmp|lokalGateways/);
  // The modules never reference the gateway module; only the bridge does.
  assert.doesNotMatch(read('ios/JuspayFacade.swift'), /JuspaySdk\./);
  assert.match(read('ios/JuspayFacade.swift'), /JuspayBridgeSupportKt\.bridgeConfigureJuspay/);
  assert.doesNotMatch(read('android/src/main/java/com/lokalapps/sdk/payment/reactnative/JuspayFacade.kt'), /JuspaySdk\./);
});

test('package ships the host snippet and the facade copies, and leaves logging to Core', () => {
  assert.ok(sdkPackage.files.includes('kmp'));
  assert.ok(!sdkPackage.files.includes('kmp-host'));
  // Naming Core as a peer gives the app one copy of it, and is how Core's prebuild check finds this package. The
  // version is left to Core's Gradle plugins, which stop an app whose Core is older than the one Payment's Kotlin is
  // built on, or on another line; an exact npm pin would also refuse the newer Cores of the line, which work.
  assert.equal(sdkPackage.peerDependencies[CORE], '*');
  // The lowest Expo is stated here too, so npm names this package to an app on an older Expo. package.json can't read
  // Core's, so this holds the two together: when Core's changes, this fails until Payment's is changed with it.
  const corePackage = require(`${CORE}/package.json`);
  assert.equal(
    sdkPackage.peerDependencies.expo,
    corePackage.peerDependencies.expo,
    `package.json asks for expo ${sdkPackage.peerDependencies.expo}; ${CORE} ${corePackage.version} asks for ${corePackage.peerDependencies.expo}`,
  );
  const moduleConfig = JSON.parse(read('expo-module.config.json'));
  assert.deepEqual(moduleConfig.android.modules, ['com.lokalapps.sdk.payment.reactnative.LokalPaymentModule']);
  assert.deepEqual(moduleConfig.apple.modules, ['LokalPaymentModule']);
  for (const file of ['index.js', 'index.d.ts', 'ios/LokalPaymentModule.swift', 'android/src/main/java/com/lokalapps/sdk/payment/reactnative/LokalPaymentModule.kt']) {
    assert.doesNotMatch(read(file), /setLogger|LokalLogger/, file);
  }
});

test('package and Kotlin SDK share one version, and the package ships no Maven files', () => {
  const gradleVersion = /^version=(.+)$/m.exec(fs.readFileSync(path.join(sdkRoot, '../../kmp/sdk/gradle.properties'), 'utf8'))[1];
  assert.equal(sdkPackage.version, sdkPackage.lokalPaymentSdk.nativeVersion);
  assert.equal(gradleVersion, sdkPackage.lokalPaymentSdk.nativeVersion);
  // Apps take Payment's Kotlin libraries from Lokal's Maven repository by this version, so packing runs no Gradle.
  assert.ok(!sdkPackage.files.includes('maven'));
  assert.doesNotMatch(sdkPackage.scripts.prepack, /gradle|maven/i);
});
