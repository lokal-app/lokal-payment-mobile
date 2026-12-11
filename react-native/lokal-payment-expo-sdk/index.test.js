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
