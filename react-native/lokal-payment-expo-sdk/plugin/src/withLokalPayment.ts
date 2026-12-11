import { withLokalSdk } from '@lokal-dev/react-native-core/plugin/build';
import { type ConfigPlugin, createRunOncePlugin } from 'expo/config-plugins';

import { readStoreKitConfigurationPath, withoutStoreKitConfiguration, withStoreKitConfiguration } from './ios/withStoreKitConfiguration';
import {
  GATEWAYS_PROPERTY,
  JUSPAY_CLIENT_ID_PROPERTY,
  type LokalPaymentPluginProps,
  NATIVE_SDK_VERSION,
  PAYMENT_GRADLE_PLUGIN,
  pkg,
  readGateways,
  readJuspayClientId,
} from './options';

/**
 * Adds Payment to the app's one Kotlin project, which @lokal-dev/react-native-core holds. List that package first in
 * app.json's plugins. The gateways and Juspay's client id go to the project as Gradle properties:
 * kmp/lokal-sdk.gradle.kts reads the gateways to set Payment's DSL and to pick each optional bridge's variant under
 * kmp/optional-bridges (found through `sdkPackageDir`, which Core gives that file), and Juspay's host contributors
 * read the client id. Payment's Kotlin libraries and its Gradle plugin come from Lokal's Maven repository, at this
 * package's `lokalPaymentSdk.nativeVersion`; the package ships none. Core puts its Android host plugin on the app
 * module itself, where Juspay's Android wiring runs.
 */
const withLokalPayment: ConfigPlugin<LokalPaymentPluginProps | void> = (config, props) => {
  const options = props ?? {};
  const gateways = readGateways(options.gateways ?? []);
  const juspayClientId = readJuspayClientId(options.juspay);
  const storeKitConfiguration = readStoreKitConfigurationPath(options.storeKitConfiguration);
  config = withLokalSdk(config, {
    name: pkg.name,
    gradlePlugin: { id: PAYMENT_GRADLE_PLUGIN, version: NATIVE_SDK_VERSION },
    properties: {
      [GATEWAYS_PROPERTY]: gateways.join(','),
      ...(juspayClientId === undefined ? {} : { [JUSPAY_CLIENT_ID_PROPERTY]: juspayClientId }),
    },
  });
  // Core's host plugin adds its scheme pre-action by editing the scheme in place, so the StoreKit selection survives
  // whichever of the two runs first.
  return storeKitConfiguration
    ? withStoreKitConfiguration(config, { path: storeKitConfiguration })
    : withoutStoreKitConfiguration(config);
};

export = createRunOncePlugin(withLokalPayment, pkg.name, pkg.version);
