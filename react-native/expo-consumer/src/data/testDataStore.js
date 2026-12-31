import { File, Paths } from 'expo-file-system';
import { DEFAULT_JUSPAY_CONFIGURE_JSON, DEFAULT_PAYMENT_ORDER_JSON } from './demoData';

// The test data a tester saved, kept in a file so it outlives the app's process. Only the
// values that differ from the defaults are kept, so an untouched item follows the default
// of the build that runs. The file is plain text in the app's own documents folder.

const FILE_NAME = 'saved-test-data.json';

function savedFile() {
  return new File(Paths.document, FILE_NAME);
}

/** The test data to start with: what was saved, and the default for everything else. */
export function loadTestData() {
  const data = {
    juspayConfigureInput: DEFAULT_JUSPAY_CONFIGURE_JSON,
    paymentOrderInputs: { ...DEFAULT_PAYMENT_ORDER_JSON },
  };
  try {
    const file = savedFile();
    if (!file.exists) return data;
    const saved = JSON.parse(file.textSync());
    if (typeof saved?.juspayConfigure === 'string') {
      data.juspayConfigureInput = saved.juspayConfigure;
    }
    for (const code of Object.keys(DEFAULT_PAYMENT_ORDER_JSON)) {
      const order = saved?.orders?.[code];
      if (typeof order === 'string') data.paymentOrderInputs[code] = order;
    }
  } catch (error) {
    // A file that can't be read is the same as none: the defaults are what the tester gets.
    console.warn('Saved test data could not be read', error);
  }
  return data;
}

/** Keeps the values that differ from the defaults; with none, removes the file. */
export function storeTestData(juspayConfigureInput, paymentOrderInputs) {
  const saved = { orders: {} };
  if (juspayConfigureInput !== DEFAULT_JUSPAY_CONFIGURE_JSON) {
    saved.juspayConfigure = juspayConfigureInput;
  }
  for (const code of Object.keys(DEFAULT_PAYMENT_ORDER_JSON)) {
    if (paymentOrderInputs[code] !== DEFAULT_PAYMENT_ORDER_JSON[code]) {
      saved.orders[code] = paymentOrderInputs[code];
    }
  }
  try {
    const file = savedFile();
    const empty = saved.juspayConfigure === undefined && Object.keys(saved.orders).length === 0;
    if (empty) {
      if (file.exists) file.delete();
      return;
    }
    if (!file.exists) file.create();
    file.write(JSON.stringify(saved));
  } catch (error) {
    console.warn('Test data could not be saved', error);
  }
}
