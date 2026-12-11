/** Expo names the generated Xcode project, scheme and app folder after this. */
export function requireIosProjectName(projectName: string | undefined): string {
  if (!projectName) {
    throw new Error(
      'withLokalPayment: Expo did not provide the generated iOS project name.',
    );
  }
  return projectName;
}
