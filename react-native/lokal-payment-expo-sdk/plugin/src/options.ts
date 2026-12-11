import fs from 'fs';
import path from 'path';

/** Options from app.json. Checked at runtime, so typed as unknown. */
export type LokalPaymentPluginProps = {
  gateways?: unknown;
  juspay?: { clientId?: unknown };
  storeKitConfiguration?: unknown;
};

type PackageJson = { name: string; version: string; lokalPaymentSdk?: { nativeVersion?: unknown } };

// Compiled to plugin/build, at the same depth as plugin/src.
export const PACKAGE_DIR = path.resolve(__dirname, '..', '..');

export const pkg: PackageJson = JSON.parse(fs.readFileSync(path.join(PACKAGE_DIR, 'package.json'), 'utf8'));

/** The Payment SDK version this package builds against: its runtime and its Gradle plugins. */
export const NATIVE_SDK_VERSION = requireNativeSdkVersion(pkg);

/**
 * Payment's one Gradle plugin, a Settings plugin. @lokal-dev/react-native-core names it in the app's settings, which puts
 * Payment's jar on the settings classpath; Core's Gradle plugins find Payment's hooks there and nest `payment { }` into
 * `lokalSdkHost`. Juspay's Maven repository and its Android app-module wiring come through those hooks too.
 */
export const PAYMENT_GRADLE_PLUGIN = 'com.lokalapps.sdk.payment.settings';

/**
 * The Gradle property that carries app.json's gateways to the app's Kotlin project. This package's
 * kmp/lokal-sdk.gradle.kts sets Payment's DSL from it and picks each optional bridge's variant.
 */
export const GATEWAYS_PROPERTY = 'lokalGateways';

/** The Gradle property Juspay's host contributors read the client id from, on both platforms. */
export const JUSPAY_CLIENT_ID_PROPERTY = 'juspayClientId';

export function requireNativeSdkVersion(packageJson: PackageJson | undefined): string {
  const version = packageJson?.lokalPaymentSdk?.nativeVersion;
  if (typeof version !== 'string' || !version.trim()) {
    throw new Error('withLokalPayment: package.json must declare lokalPaymentSdk.nativeVersion.');
  }
  return version.trim();
}

/**
 * app.json's gateways, as codes: lowercase identifiers such as "razorpay_checkout". Only the shape is checked here;
 * the Kotlin file checks each code against Payment's Gradle plugin, so this package needs no copy of the enum.
 */
export function readGateways(value: unknown): string[] {
  if (!Array.isArray(value)) {
    throw new Error('withLokalPayment: gateways must be a list of gateway codes, such as ["razorpay_checkout"].');
  }
  const gateways = value.map((gateway: unknown, index) => {
    if (typeof gateway !== 'string') {
      throw new Error(`withLokalPayment: gateways[${index}] must be a gateway code, such as "razorpay_checkout".`);
    }
    const normalized = gateway.trim().toLowerCase();
    if (!/^[a-z][a-z0-9_]*$/.test(normalized)) {
      throw new Error(
        `withLokalPayment: gateways[${index}] must be a nonblank identifier containing only letters, numbers and underscores.`,
      );
    }
    return normalized;
  });
  return [...new Set(gateways)];
}

/**
 * app.json's juspay.clientId, or undefined. Only its JS type and the one-line shape a Gradle property needs are checked
 * here; Juspay's host contributors validate the value.
 */
export function readJuspayClientId(juspay: LokalPaymentPluginProps['juspay']): string | undefined {
  const clientId = juspay?.clientId;
  if (clientId === undefined) return undefined;
  if (typeof clientId !== 'string') {
    throw new Error('withLokalPayment: juspay.clientId must be a string.');
  }
  if (/[\r\n]/.test(clientId)) {
    throw new Error('withLokalPayment: juspay.clientId must be a single line.');
  }
  return clientId;
}
