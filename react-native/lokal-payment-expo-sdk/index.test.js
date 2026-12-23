const assert = require('node:assert/strict');
const fs = require('node:fs');
const Module = require('node:module');
const path = require('node:path');
const test = require('node:test');

// index.js asks for the native module as it loads, and there is none outside an app. These stand in for its two
// imports, so the plain JavaScript in it can be tested. Each call loads index.js again, with the native module given.
function loadIndex(nativeModule = {}) {
  const load = Module._load;
  Module._load = function stubbed(request, ...rest) {
    if (request === 'expo') return { requireNativeModule: () => nativeModule };
    if (request === '@lokal-dev/react-native-core') return { bridgeJsonText: JSON.stringify };
    return load.call(this, request, ...rest);
  };
  try {
    delete require.cache[require.resolve('./index.js')];
    return require('./index.js');
  } finally {
    Module._load = load;
  }
}

const KOTLIN_UPI_APP = '../../kmp/sdk/shared/src/commonMain/kotlin/com/lokalapps/sdk/payment/upi/UpiApp.kt';
const kotlin = fs.readFileSync(path.join(__dirname, KOTLIN_UPI_APP), 'utf8');
const types = fs.readFileSync(path.join(__dirname, 'index.d.ts'), 'utf8');

// `@SerialName("key") val property` in `data class UpiApp( … )`: the backend's key for each property.
const kotlinFields = [...(/data class UpiApp\(([\s\S]*?)\n\)/.exec(kotlin)[1]).matchAll(/@SerialName\("([^"]+)"\)\s+val\s+(\w+)/g)]
  .map(([, key, property]) => ({ key, property }));
// `@SerialName("value")` on each entry of `enum class UpiAction`.
const kotlinActions = [...(/enum class UpiAction\([^)]*\)\s*\{([\s\S]*?)\n\}/.exec(kotlin)[1]).matchAll(/@SerialName\("([^"]+)"\)/g)]
  .map(([, value]) => value);

const keysOfType = (name) => [...new RegExp(`export type ${name} = \\{([\\s\\S]*?)\\n\\};`).exec(types)[1].matchAll(/^  (\w+)\??:/gm)]
  .map(([, key]) => key);

// What goes to the backend is the Kotlin SDK's JSON text, made in native code. index.js only parses it.
test('gatewayStatusJson and installedUpiAppsJson give the native JSON text, parsed', async () => {
  const report = { payment_sdk_version: '9.9.9', available: [], unavailable: [] };
  const apps = [{ display_name: 'Demo Pay', package_name: null, url_scheme: 'demopay://', supports: ['pay'] }];
  const { LokalPayment } = loadIndex({
    gatewayStatusJson: async () => JSON.stringify(report),
    installedUpiAppsJson: async () => JSON.stringify(apps),
  });
  assert.deepEqual(await LokalPayment.gatewayStatusJson(), report);
  assert.deepEqual(await LokalPayment.installedUpiAppsJson(), apps);
});

// The entry's name and what identifies it cross, for native code to make the Kotlin SDK's UpiApp of, whichever
// shape the entry came in. Its supported actions don't: they have no part in finding an icon.
test('upiAppIcon passes the name, package and URL scheme of the entry, from either shape', async () => {
  const asked = [];
  const { LokalPayment } = loadIndex({
    upiAppIcon: async (...sent) => {
      const [, packageName] = sent;
      asked.push(sent);
      return packageName && `file:///cache/${packageName}.png`;
    },
  });
  const android = { displayName: 'Demo Pay', packageName: 'com.example.demopay', urlScheme: null, supports: ['pay'] };
  const ios = { displayName: 'Demo Pay', packageName: null, urlScheme: 'demopay://', supports: ['pay', 'mandate'] };
  // An entry of installedUpiAppsJson() names them with the backend's keys.
  const androidJson = { display_name: 'Demo Pay', package_name: 'com.example.demopay', url_scheme: null, supports: ['pay'] };
  const iosJson = { display_name: 'Demo Pay', package_name: null, url_scheme: 'demopay://', supports: ['pay', 'mandate'] };
  assert.equal(await LokalPayment.upiAppIcon(android), 'file:///cache/com.example.demopay.png');
  assert.equal(await LokalPayment.upiAppIcon(ios), null);
  assert.equal(await LokalPayment.upiAppIcon(androidJson), 'file:///cache/com.example.demopay.png');
  assert.equal(await LokalPayment.upiAppIcon(iosJson), null);
  assert.deepEqual(asked, [
    ['Demo Pay', 'com.example.demopay', null],
    ['Demo Pay', null, 'demopay://'],
    ['Demo Pay', 'com.example.demopay', null],
    ['Demo Pay', null, 'demopay://'],
  ]);
});

// The types are written by hand, so these hold their keys to the Kotlin SDK's.
test('the types name the same keys and actions as the Kotlin SDK', () => {
  assert.deepEqual(keysOfType('UpiApp'), kotlinFields.map(({ property }) => property));
  assert.deepEqual(keysOfType('UpiAppJson'), kotlinFields.map(({ key }) => key));
  const actions = /export type UpiAction = ([^;]+);/.exec(types)[1].split('|').map((value) => value.trim().replace(/'/g, ''));
  assert.deepEqual(actions, kotlinActions);
});

test('the report types name the same keys as the Kotlin SDK', () => {
  const kotlinStatus = fs.readFileSync(path.join(__dirname, '../../kmp/sdk/shared/src/commonMain/kotlin/com/lokalapps/sdk/payment/model/GatewayMetadata.kt'), 'utf8');
  // `@SerialName("key") val property`, or `val property` alone, in each data class: the backend's key for each.
  const keysOf = (name) => [...(new RegExp(`data class ${name}\\(([\\s\\S]*?)\\n\\)`).exec(kotlinStatus)[1])
    .matchAll(/(?:@SerialName\("([^"]+)"\)\s+)?val\s+(\w+)/g)].map(([, key, property]) => ({ key: key ?? property, property }));
  for (const [kotlinName, jsonType] of [
    ['GatewayStatusReport', 'GatewayStatusReportJson'],
    ['AvailableGateway', 'AvailableGatewayJson'],
    ['UnavailableGateway', 'UnavailableGatewayJson'],
    ['GatewayMetadata', 'GatewayMetadataJson'],
  ]) {
    const fields = keysOf(kotlinName);
    assert.ok(fields.length > 0, `nothing read for ${kotlinName}`);
    assert.deepEqual(keysOfType(kotlinName), fields.map(({ property }) => property), `${kotlinName}'s JS type`);
    assert.deepEqual(keysOfType(jsonType), fields.map(({ key }) => key), `${jsonType}`);
  }
});
