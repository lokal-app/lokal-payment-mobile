export type PaymentGateway = string;

/** The backend's payment-order object, passed to `pay` as it arrived. */
export type PaymentOrder = {
  payment_order_id: string;
  gateway_checkout: PaymentGateway;
  gateway_checkout_config: Record<string, unknown>;
  metadata?: Record<string, unknown> | null;
  [backendField: string]: unknown;
};

export type CancelReason = 'user_dismissed' | 'unknown';

export type PaymentGatewayEvent =
  | { type: 'ui_presented' }
  | { type: 'ui_dismissed' }
  | { type: 'success'; gatewayData: Record<string, unknown> }
  | { type: 'cancelled'; reason: CancelReason }
  | {
      type: 'failure';
      code: string | null;
      message: string;
      gatewayData: Record<string, unknown> | null;
    }
  | { type: 'pending'; gatewayData: Record<string, unknown> }
  | { type: 'bridge_contract_error'; message: string };

/**
 * The body to POST, unchanged, to the backend's results API. Keys that don't apply to the
 * outcome are omitted, not sent as null.
 */
export type PaymentResultBody = {
  payment_order_id: string;
  gateway_checkout: PaymentGateway;
  status: 'success' | 'pending' | 'failure' | 'cancelled';
  /** Always on success and pending; on failure only when the gateway supplied raw data. */
  gateway_checkout_data?: Record<string, unknown>;
  /** The order's metadata, when it had any. */
  metadata?: Record<string, unknown>;
  cancel_reason?: CancelReason;
  failure_code?: string;
  failure_message?: string;
};

export type LokalPaymentEvent = {
  operationId: string;
  paymentOrderId: string;
  gateway: PaymentGateway;
  event: PaymentGatewayEvent;
  metadata: Record<string, unknown> | null;
  /** Set for success, pending, failure and cancelled; null for UI events and bridge errors. */
  resultBody: PaymentResultBody | null;
};

export type GatewayMetadata = {
  moduleVersion: string;
  vendorSdkVersion: string;
  extras: Record<string, string>;
};

export type AvailableGateway = {
  gateway: PaymentGateway;
  metadata: GatewayMetadata;
};

export type UnavailableGateway = {
  gateway: PaymentGateway;
  reasonCode: string;
  reasonMessage: string;
  metadata: GatewayMetadata;
};

export type GatewayStatusReport = {
  paymentSdkVersion: string;
  available: AvailableGateway[];
  unavailable: UnavailableGateway[];
};

/** A gateway's metadata with the backend's keys. `extras` is left out when the gateway has none. */
export type GatewayMetadataJson = {
  module_version: string;
  vendor_sdk_version: string;
  extras?: Record<string, string>;
};

export type AvailableGatewayJson = {
  gateway_checkout: PaymentGateway;
  metadata: GatewayMetadataJson;
};

export type UnavailableGatewayJson = {
  gateway_checkout: PaymentGateway;
  reason_code: string;
  reason_message: string;
  metadata: GatewayMetadataJson;
};

/** A gateway status report with the backend's keys: what `LokalPayment.gatewayStatusJson()` resolves with. */
export type GatewayStatusReportJson = {
  payment_sdk_version: string;
  available: AvailableGatewayJson[];
  unavailable: UnavailableGatewayJson[];
};

export type UpiApp = {
  displayName: string;
  packageName: string | null;
  urlScheme: string | null;
  /**
   * The UPI links the app takes. Android reads it from the OS; iOS from the
   * SDK's own list, where an app is marked for mandates only once that is known.
   */
  supports: UpiAction[];
};

/** A one-time payment (`upi://pay`) or an AutoPay mandate (`upi://mandate`). */
export type UpiAction = 'pay' | 'mandate';

/**
 * A UPI app with the backend's keys: an entry of what `LokalPayment.installedUpiAppsJson()` resolves with, and
 * what an entry of the UPI intent gateway's `allowed_apps` takes.
 */
export type UpiAppJson = {
  display_name: string;
  package_name: string | null;
  url_scheme: string | null;
  supports: UpiAction[];
};

export type PaymentSubscription = { remove(): void };

export declare const LokalPayment: {
  /**
   * Starts a payment from the backend's create-order response, passed as received.
   * Resolves with the operation ID; the outcome arrives on the payment event listener,
   * never through this promise.
   *
   * @throws Rejects with code `invalid_payment_order` when the order violates the envelope.
   *   That is a backend contract violation, not a payment outcome; nothing was started and
   *   no event follows.
   */
  pay(order: PaymentOrder): Promise<string>;
  gatewayStatus(): Promise<GatewayStatusReport>;
  installedUpiApps(): Promise<UpiApp[]>;
  /**
   * The gateway status report with the backend's keys, to send to the backend. The Kotlin SDK's
   * `GatewayStatusReport.toJson()` makes it, in native code, so it is the same from Android, iOS and here. It reads
   * the gateways again on every call: call it when sending, not from a report read earlier.
   */
  gatewayStatusJson(): Promise<GatewayStatusReportJson>;
  /**
   * The UPI apps on the phone with the backend's keys, to send to the backend, all of them or the entries the app
   * keeps. The Kotlin SDK's `List<UpiApp>.toJsonArray()` makes it, in native code.
   */
  installedUpiAppsJson(): Promise<UpiAppJson[]>;
  /**
   * The app's launcher icon, for a list of UPI apps the app draws itself: the `file://` URI of a PNG in the app's
   * cache, for an `<Image>`'s `source.uri`. Takes an entry of `installedUpiApps()` or of `installedUpiAppsJson()`.
   * Android only: it resolves with `null` on iOS, which can't read another app's icon, and when the app is no
   * longer installed.
   */
  upiAppIcon(app: UpiApp | UpiAppJson): Promise<string | null>;
  juspayConfigure(
    initPayload: Record<string, unknown>,
    tenantId?: string | null,
  ): Promise<void>;
  addListener(listener: (event: LokalPaymentEvent) => void): PaymentSubscription;
};
