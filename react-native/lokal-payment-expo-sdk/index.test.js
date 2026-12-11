const assert = require('node:assert/strict');
const fs = require('node:fs');
const Module = require('node:module');
const path = require('node:path');
const test = require('node:test');

// index.js asks for the native module as it loads, and there is none outside an app. These stand in for its two
// imports, so the plain JavaScript in it can be tested.
function loadIndex() {
  const load = Module._load;
  Module._load = function stubbed(request, ...rest) {
    if (request === 'expo') return { requireNativeModule: () => ({}) };
    if (request === '@lokal-dev/react-native-core') return { bridgeJsonText: JSON.stringify };
    return load.call(this, request, ...rest);
  };
  try {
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

// The keys are written twice: in the Kotlin SDK, where they come from, and in index.js. A Kotlin app sends the
// backend List<UpiApp>.toJsonArray(); a React Native app sends UpiApp.toJsonArray(apps). The backend must see one shape.
test("UpiApp.toJsonArray gives an app the keys Kotlin's JSON has", () => {
  const { UpiApp } = loadIndex();
  assert.ok(kotlinFields.length > 0 && kotlinActions.length > 0, `nothing read from ${KOTLIN_UPI_APP}`);

  // An app as JS has it: Kotlin's property names. Each value names its property, so a key fed from the wrong one shows.
  const app = Object.fromEntries(kotlinFields.map(({ property }) => [property, property === 'supports' ? kotlinActions : `the ${property}`]));
  const expected = Object.fromEntries(kotlinFields.map(({ key, property }) => [key, app[property]]));

  assert.deepEqual(UpiApp.toJsonArray([app]), [expected], `index.js and ${KOTLIN_UPI_APP} disagree on a UPI app's keys`);
});

test('the types name the same keys and actions as the Kotlin SDK', () => {
  assert.deepEqual(keysOfType('UpiApp'), kotlinFields.map(({ property }) => property));
  assert.deepEqual(keysOfType('UpiAppJson'), kotlinFields.map(({ key }) => key));
  const actions = /export type UpiAction = ([^;]+);/.exec(types)[1].split('|').map((value) => value.trim().replace(/'/g, ''));
  assert.deepEqual(actions, kotlinActions);
});

test('toJsonArray leaves the apps it is given as they were', () => {
  const { UpiApp } = loadIndex();
  const apps = [{ displayName: 'PhonePe', packageName: 'com.phonepe.app', urlScheme: null, supports: ['pay'] }];
  const before = JSON.stringify(apps);
  const [json] = UpiApp.toJsonArray(apps);
  json.supports.push('mandate');
  assert.equal(JSON.stringify(apps), before);
});

// The backend's JSON, as the Kotlin SDK writes it: BackendJsonFixtureTest in kmp/sdk/shared holds Kotlin's
// GatewayStatusReport.toJson() and List<UpiApp>.toJsonArray() to this file, and these tests hold index.js to it.
const FIXTURE = 'test-fixtures/backend-json.json';
const fixture = JSON.parse(fs.readFileSync(path.join(__dirname, FIXTURE), 'utf8'));

// The fixture's samples as gatewayStatus() and installedUpiApps() give them to JS: the bridge's keys, and an empty
// extras object where Kotlin has an empty map.
const sampleReport = {
  paymentSdkVersion: '9.9.9',
  available: [
    { gateway: 'upi_intent', metadata: { moduleVersion: '9.9.9', vendorSdkVersion: 'none', extras: {} } },
    {
      gateway: 'juspay',
      metadata: { moduleVersion: '9.9.9', vendorSdkVersion: '1.2.3', extras: { environment: 'sandbox', clientName: 'demo_client' } },
    },
  ],
  unavailable: [
    {
      gateway: 'native_iap',
      reasonCode: 'unsupported_platform',
      reasonMessage: "In-app purchase isn't supported on Android.",
      metadata: { moduleVersion: '9.9.9', vendorSdkVersion: 'unsupported', extras: {} },
    },
  ],
};
const sampleApps = [
  { displayName: 'Demo Pay', packageName: 'com.example.demopay', urlScheme: null, supports: ['pay'] },
  { displayName: 'Sample UPI', packageName: null, urlScheme: 'sampleupi://', supports: ['pay', 'mandate'] },
];

test("GatewayStatusReport.toJson gives the backend what Kotlin's toJson() gives", () => {
  const { GatewayStatusReport } = loadIndex();
  assert.deepEqual(GatewayStatusReport.toJson(sampleReport), fixture.gateway_status_report, `index.js and ${FIXTURE} disagree`);
});

test("UpiApp.toJsonArray gives the backend what Kotlin's toJsonArray() gives", () => {
  const { UpiApp } = loadIndex();
  assert.deepEqual(UpiApp.toJsonArray(sampleApps), fixture.upi_apps, `index.js and ${FIXTURE} disagree`);
});

test('GatewayStatusReport.toJson leaves the report it is given as it was', () => {
  const { GatewayStatusReport } = loadIndex();
  const report = structuredClone(sampleReport);
  const json = GatewayStatusReport.toJson(report);
  json.available[1].metadata.extras.environment = 'changed';
  json.available.pop();
  assert.deepEqual(report, sampleReport);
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
