import Foundation
import ExpoModulesCore
import LokalReactNativeCore
import LokalSdkKmp

private let gatewayNotIncludedPrefix = "gateway_not_included:"

func invokeJuspayConfigure(initPayloadJson: String, tenantId: String?) throws {
  do {
    try JuspayBridgeSupportKt.bridgeConfigureJuspay(
      initPayloadJson: initPayloadJson,
      tenantId: tenantId
    )
  } catch {
    guard (error as NSError).localizedDescription.hasPrefix(gatewayNotIncludedPrefix) else {
      throw error
    }
    throw Exception(
      name: "GatewayNotIncluded",
      description: "Juspay gateway not enabled — add 'juspay' to the gateways config.",
      code: "gateway_not_included"
    )
  }
}
