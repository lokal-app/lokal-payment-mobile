import ExpoModulesCore
import Foundation
import LokalReactNativeCore
import LokalSdkKmp

private let paymentEventName = "onPaymentEvent"

private struct GatewayMetadataRecord: Record {
  @Field var moduleVersion: String
  @Field var vendorSdkVersion: String
  @Field var extras: [String: String]
}

private struct AvailableGatewayRecord: Record {
  @Field var gateway: String
  @Field var metadata: GatewayMetadataRecord
}

private struct UnavailableGatewayRecord: Record {
  @Field var gateway: String
  @Field var reasonCode: String
  @Field var reasonMessage: String
  @Field var metadata: GatewayMetadataRecord
}

private struct GatewayStatusReportRecord: Record {
  @Field var paymentSdkVersion: String
  @Field var available: [AvailableGatewayRecord]
  @Field var unavailable: [UnavailableGatewayRecord]
}

private struct UpiAppRecord: Record {
  @Field var displayName: String
  @Field var packageName: String?
  @Field var urlScheme: String?
  @Field var supports: [String]
}

private struct PaymentGatewayEventRecord: Record {
  @Field var type: String
  @Field var gatewayData: [String: Any]?
  @Field var reason: String?
  @Field var code: String?
  @Field var message: String?
}

private struct LokalPaymentEventRecord: Record {
  @Field var operationId: String
  @Field var paymentOrderId: String
  @Field var gateway: String
  @Field var event: PaymentGatewayEventRecord
  @Field var metadata: [String: Any]?
  @Field var resultBody: [String: Any]?
}

private extension LokalPaymentEvent {
  func toBridgeRecord() throws -> LokalPaymentEventRecord {
    let record = LokalPaymentEventRecord()
    record.operationId = operationId
    record.paymentOrderId = paymentOrderId
    record.gateway = gateway.code
    record.event = try event.toBridgeRecord()
    record.metadata = try BridgeJson.property("metadata", of: self) as? [String: Any]
    if let body = resultBodyJson() {
      record.resultBody = try JSONSerialization.jsonObject(with: Data(body.utf8)) as? [String: Any]
    }
    return record
  }

  /// The event JS gets when this one couldn't be converted: its ids, and the failure as the
  /// same `bridge_contract_error` an unknown event subtype produces.
  func contractErrorRecord(_ error: Error) -> LokalPaymentEventRecord {
    let record = LokalPaymentEventRecord()
    record.operationId = operationId
    record.paymentOrderId = paymentOrderId
    record.gateway = gateway.code
    let event = PaymentGatewayEventRecord()
    event.type = "bridge_contract_error"
    event.message = "Could not convert \(String(describing: type(of: self.event))): \(error.localizedDescription)"
    record.event = event
    return record
  }
}

private extension PaymentGatewayEvent {
  func toBridgeRecord() throws -> PaymentGatewayEventRecord {
    let record = PaymentGatewayEventRecord()
    switch self {
    case is PaymentGatewayEventGatewayUiPresented:
      record.type = "ui_presented"
    case is PaymentGatewayEventGatewayUiDismissed:
      record.type = "ui_dismissed"
    case let success as PaymentGatewayEventPaymentResultSuccess:
      record.type = "success"
      record.gatewayData = try BridgeJson.property("gatewayData", of: success) as? [String: Any]
    case let cancelled as PaymentGatewayEventPaymentResultCancelled:
      record.type = "cancelled"
      record.reason = cancelled.reason.name.lowercased()
    case let failure as PaymentGatewayEventPaymentResultFailure:
      record.type = "failure"
      record.code = failure.code
      record.message = failure.message
      record.gatewayData = try BridgeJson.property("gatewayData", of: failure) as? [String: Any]
    case let pending as PaymentGatewayEventPaymentResultPending:
      record.type = "pending"
      record.gatewayData = try BridgeJson.property("gatewayData", of: pending) as? [String: Any]
    default:
      // Kotlin/Native cannot make this switch exhaustive without SKIE. Never
      // disguise an SDK evolution as a valid payment event.
      record.type = "bridge_contract_error"
      record.message = "Unhandled PaymentGatewayEvent subtype: \(String(describing: type(of: self)))"
    }
    return record
  }
}

private extension GatewayMetadata {
  func toBridgeRecord() -> GatewayMetadataRecord {
    let record = GatewayMetadataRecord()
    record.moduleVersion = moduleVersion
    record.vendorSdkVersion = vendorSdkVersion
    record.extras = extras
    return record
  }
}

private extension AvailableGateway {
  func toBridgeRecord() -> AvailableGatewayRecord {
    let record = AvailableGatewayRecord()
    record.gateway = gateway.code
    record.metadata = metadata.toBridgeRecord()
    return record
  }
}

private extension UnavailableGateway {
  func toBridgeRecord() -> UnavailableGatewayRecord {
    let record = UnavailableGatewayRecord()
    record.gateway = gateway.code
    record.reasonCode = reasonCode
    record.reasonMessage = reasonMessage
    record.metadata = metadata.toBridgeRecord()
    return record
  }
}

private extension GatewayStatusReport {
  func toBridgeRecord() -> GatewayStatusReportRecord {
    let record = GatewayStatusReportRecord()
    record.paymentSdkVersion = paymentSdkVersion
    record.available = available.map { $0.toBridgeRecord() }
    record.unavailable = unavailable.map { $0.toBridgeRecord() }
    return record
  }
}

private extension UpiApp {
  func toBridgeRecord() -> UpiAppRecord {
    let record = UpiAppRecord()
    record.displayName = displayName
    record.packageName = packageName
    record.urlScheme = urlScheme
    record.supports = supports.map { $0.host }
    return record
  }
}

public final class LokalPaymentModule: Module {
  private var paymentEventTask: Task<Void, Never>?

  public func definition() -> ModuleDefinition {
    Name("LokalPayment")
    Events(paymentEventName)

    OnStartObserving(paymentEventName) {
      guard self.paymentEventTask == nil else { return }
      self.paymentEventTask = Task { [weak self] in
        guard let self else { return }
        for await event in LokalPaymentSdk.shared.paymentEvents {
          // sendEvent, with the record as a dictionary, is in every Expo this package supports (54 and later).
          // A module's own emit(event:payload:) came later.
          let record: LokalPaymentEventRecord
          do {
            record = try event.toBridgeRecord()
          } catch {
            record = event.contractErrorRecord(error)
          }
          self.sendEvent(paymentEventName, record.toDictionary(appContext: self.appContext))
        }
      }
    }

    OnStopObserving(paymentEventName) {
      self.stopPaymentEventObservation()
    }

    OnDestroy {
      self.stopPaymentEventObservation()
    }

    AsyncFunction("pay") { (orderJson: String) throws -> String in
      // The backend's payment-order object as JSON text, exactly as JS received it. Kotlin
      // takes it as text too: a Swift-built dictionary cannot be cast back to a JsonObject.
      do {
        return try LokalPaymentSdk.shared.pay(orderJson: orderJson)
      } catch {
        // The code Android rejects with: without it Expo derives ERR_INVALID_PAYMENT_ORDER from the name.
        throw Exception(
          name: "InvalidPaymentOrder",
          description: error.localizedDescription,
          code: "invalid_payment_order"
        )
      }
    }.runOnQueue(.main)

    AsyncFunction("gatewayStatus") { () -> GatewayStatusReportRecord in
      LokalPaymentSdk.shared.gatewayStatus().toBridgeRecord()
    }

    AsyncFunction("installedUpiApps") { () -> [UpiAppRecord] in
      LokalPaymentSdk.shared.installedUpiApps().map { $0.toBridgeRecord() }
    }

    // What goes to the backend, as the SDK's own JSON text: the package's JS parses it and maps no key.
    AsyncFunction("gatewayStatusJson") { () -> String in
      LokalPaymentSdk.shared.gatewayStatus().toJson()
    }

    AsyncFunction("installedUpiAppsJson") { () -> String in
      // Kotlin's JsonArray reaches Swift as an array typed by its elements, and reading one under that type aborts
      // the app: each is a JsonObject, which Swift sees as a dictionary (see BridgeJson). Held as an NSArray it is
      // never read here: it goes back to Kotlin as it came, and Kotlin writes the text.
      let apps = UpiAppKt.toJsonArray(LokalPaymentSdk.shared.installedUpiApps()) as NSArray
      return try BridgeJson.text(from: BridgeJson.value(fromKotlin: apps))
    }

    // The SDK decides whether there is an icon: none on iOS today, which can't read another app's. The app is
    // made from the entry JS sent and isn't looked up: that would probe every known URL scheme again. What the
    // app supports has no part in finding its icon, so it doesn't cross and is left empty.
    AsyncFunction("upiAppIcon") { (displayName: String, packageName: String?, urlScheme: String?) -> String? in
      UpiApp(displayName: displayName, packageName: packageName, urlScheme: urlScheme, supports: []).iconFileUri()
    }

    AsyncFunction("juspayConfigure") { (initPayloadJson: String, tenantId: String?) in
      try invokeJuspayConfigure(initPayloadJson: initPayloadJson, tenantId: tenantId)
    }.runOnQueue(.main)
  }

  private func stopPaymentEventObservation() {
    paymentEventTask?.cancel()
    paymentEventTask = nil
  }
}
