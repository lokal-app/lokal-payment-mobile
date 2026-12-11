export function describeError(error) {
  const code = error?.code ? `${error.code}: ` : '';
  return `${code}${error?.message ?? String(error)}`;
}

export function bridgeStatus(report, gatewayCode) {
  const available = report?.available?.find((item) => item.gateway === gatewayCode);
  if (available) {
    return {
      label: 'Ready',
      tone: 'ready',
      detail: `module ${available.metadata.moduleVersion} · vendor ${available.metadata.vendorSdkVersion}`,
    };
  }

  const unavailable = report?.unavailable?.find((item) => item.gateway === gatewayCode);
  if (unavailable) {
    return { label: 'Unavailable', tone: 'unavailable', detail: unavailable.reasonMessage };
  }

  return {
    label: 'Not reported',
    tone: 'unknown',
    detail: 'The gateway module has not registered on this platform.',
  };
}

export function rawJson(value) {
  return value === undefined ? 'undefined' : JSON.stringify(value, null, 2);
}

export function parseJsonObject(json, label) {
  const value = JSON.parse(json);
  if (!value || typeof value !== 'object' || Array.isArray(value)) {
    throw new Error(`${label} must be a JSON object.`);
  }
  return value;
}

export function paymentOrderPreview(json) {
  try {
    return JSON.parse(json).payment_order_id ?? 'No payment_order_id';
  } catch {
    return 'Invalid JSON';
  }
}

export function configurePreview(json) {
  try {
    const value = JSON.parse(json);
    return value.tenantId ? `tenantId: ${value.tenantId}` : 'tenantId: SDK default';
  } catch {
    return 'Invalid JSON';
  }
}
