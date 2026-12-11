import {
  type ConfigPlugin,
  withDangerousMod,
  withXcodeProject,
  type XcodeProject,
} from 'expo/config-plugins';
import fs from 'fs';
import path from 'path';

import { requireIosProjectName } from './projectName';

/**
 * Selects a local StoreKit configuration file in the shared scheme's Run action,
 * so native_iap purchases can be tested without App Store Connect products.
 * Xcode only accepts a file that is part of the project, so it is also added to
 * the project navigator, but never to a target. Xcode applies it only when the
 * app is run from Xcode, not via `expo run:ios`.
 */
export const withStoreKitConfiguration: ConfigPlugin<{ path: string }> = (
  config,
  { path: configuredPath },
) => {
  config = withXcodeProject(config, (config) => {
    const { projectRoot, platformProjectRoot } = config.modRequest;
    addStoreKitFileReference(
      config.modResults,
      path.relative(platformProjectRoot, path.resolve(projectRoot, configuredPath)),
    );
    return config;
  });

  return withDangerousMod(config, [
    'ios',
    async (config) => {
      const { projectRoot } = config.modRequest;
      const storeKitFile = path.resolve(projectRoot, configuredPath);
      if (!fs.existsSync(storeKitFile)) {
        throw new Error(`withStoreKitConfiguration: file not found: ${storeKitFile}`);
      }

      const scheme = sharedSchemePath(config.modRequest);
      fs.writeFileSync(
        scheme,
        setStoreKitConfigurationReference(
          fs.readFileSync(scheme, 'utf8'),
          storeKitSchemeIdentifier(path.dirname(scheme), storeKitFile),
        ),
      );
      return config;
    },
  ]);
};

/**
 * Clears a StoreKit selection left in the scheme by an earlier prebuild, so
 * removing `storeKitConfiguration` also turns local StoreKit testing off
 * without `--clean`. The project navigator entry has no effect and is left.
 */
export const withoutStoreKitConfiguration: ConfigPlugin = (config) =>
  withDangerousMod(config, [
    'ios',
    async (config) => {
      const scheme = sharedSchemePath(config.modRequest);
      const contents = fs.readFileSync(scheme, 'utf8');
      const cleared = removeStoreKitConfigurationReference(contents);
      if (cleared !== contents) {
        fs.writeFileSync(scheme, cleared);
      }
      return config;
    },
  ]);

function sharedSchemePath({
  platformProjectRoot,
  projectName,
}: {
  platformProjectRoot: string;
  projectName?: string;
}): string {
  const name = requireIosProjectName(projectName);
  return path.join(platformProjectRoot, `${name}.xcodeproj`, 'xcshareddata', 'xcschemes', `${name}.xcscheme`);
}

/**
 * Adds the file to the project's main group without target membership.
 * `filePath` is relative to the `ios/` directory.
 */
export function addStoreKitFileReference(project: XcodeProject, filePath: string): void {
  const posixPath = filePath.split(path.sep).join('/');
  if (project.hasFile(posixPath)) return;
  const mainGroup = project.getFirstProject().firstProject.mainGroup;
  const file = project.addFile(posixPath, mainGroup, { lastKnownFileType: 'text' });
  // node-xcode doesn't know .storekit and writes invalid `undefined` fields.
  const reference = project.pbxFileReferenceSection()[file.fileRef];
  delete reference.fileEncoding;
  delete reference.explicitFileType;
  reference.includeInIndex = 1;
}

/** Validates the `storeKitConfiguration` option from app.json; `undefined` when unset. */
export function readStoreKitConfigurationPath(value: unknown): string | undefined {
  if (value === undefined) return undefined;
  if (typeof value !== 'string' || path.extname(value.trim()) !== '.storekit') {
    throw new Error(
      'withLokalPayment: storeKitConfiguration must be a path to a .storekit file.',
    );
  }
  return value.trim();
}

/** Xcode resolves the reference relative to the folder containing the .xcscheme file. */
export function storeKitSchemeIdentifier(schemeDir: string, storeKitFile: string): string {
  return path.relative(schemeDir, storeKitFile).split(path.sep).join('/');
}

export function setStoreKitConfigurationReference(scheme: string, identifier: string): string {
  const launchActionEnd = '   </LaunchAction>';
  if (!scheme.includes(launchActionEnd)) {
    throw new Error('withStoreKitConfiguration: the scheme has no LaunchAction.');
  }
  const reference = [
    '      <StoreKitConfigurationFileReference',
    `         identifier = "${identifier.replaceAll('&', '&amp;').replaceAll('"', '&quot;')}">`,
    '      </StoreKitConfigurationFileReference>',
    '',
  ].join('\n');
  return removeStoreKitConfigurationReference(scheme).replace(
    launchActionEnd,
    `${reference}${launchActionEnd}`,
  );
}

export function removeStoreKitConfigurationReference(scheme: string): string {
  return scheme.replace(
    /\n\s*<StoreKitConfigurationFileReference\b[\s\S]*?<\/StoreKitConfigurationFileReference>/g,
    '',
  );
}
