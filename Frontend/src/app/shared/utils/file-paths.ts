// The paths and the names of files. A relative path is always written with "/", as the backend gives it.

/** The file URL of an absolute path (or of a file URL, unchanged); every segment is encoded, so that a name may contain "#", "?" or "%". */
export function fileUrlOf(actualPath: string): string {
  if (actualPath.startsWith('file:')) return actualPath;
  const pathWithSlashes = actualPath.replace(/\\/g, '/');
  const encodedPath = pathWithSlashes.split('/')
    .map((pathSegment, segmentIndex) => segmentIndex === 0 && /^[A-Za-z]:$/.test(pathSegment) ? pathSegment : encodeURIComponent(pathSegment))
    .join('/');
  if (pathWithSlashes.startsWith('//')) return `file:${encodedPath}`; // a Windows network share: file://server/share/…
  return `file://${encodedPath.startsWith('/') ? '' : '/'}${encodedPath}`;
}

/** The last part of a path, whatever its separators. */
export function fileNameOf(path: string): string {
  return path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1);
}

/** The name of a directory, whose path may end with a separator. */
export function directoryNameOf(path: string): string {
  return fileNameOf(withoutTrailingSeparators(path));
}

/** Whether two absolute paths are the same one, whatever their Unicode form and a separator at their end. */
export function areSamePath(pathA: string | null | undefined, pathB: string | null | undefined): boolean {
  if (!pathA?.trim() || !pathB?.trim()) return false;
  return withoutTrailingSeparators(pathA.trim()).normalize('NFC') === withoutTrailingSeparators(pathB.trim()).normalize('NFC');
}

function withoutTrailingSeparators(path: string): string {
  return path.replace(/(?<=.)[\\/]+$/, '');
}

/** The relative path of the folder of an item; "" for an item of the defined folder itself. */
export function parentPathOf(relativePath: string): string {
  return relativePath.includes('/') ? relativePath.substring(0, relativePath.lastIndexOf('/')) : '';
}

/** The extension in lower case without its dot; "" when none (a name starting with its only dot has none). */
export function extensionOf(path: string): string {
  const fileName = fileNameOf(path);
  const lastDotIndex = fileName.lastIndexOf('.');
  return lastDotIndex <= 0 ? '' : fileName.substring(lastDotIndex + 1).toLowerCase();
}

/** The file name without its extension. */
export function baseNameOf(path: string): string {
  const fileName = fileNameOf(path);
  const lastDotIndex = fileName.lastIndexOf('.');
  return lastDotIndex <= 0 ? fileName : fileName.substring(0, lastDotIndex);
}
