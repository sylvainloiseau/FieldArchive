export {};

/** The type of a file saved through the save dialog: its label and its extensions, without the dot. */
export interface SavedFileType {
  name: string;
  extensions: string[];
}

/** A file type offered by the file chooser: its label and its extensions without the dot, or ['*'] for every file. */
export interface ChosenFileType {
  name: string;
  extensions: string[];
}

/** The answer of the save dialog. */
export interface SaveFileResult {
  wasSaved: boolean;
  wasCancelled?: boolean;
  filePath?: string;
  errorMessage?: string;
}

declare global {
  interface Window {
    // Absent when the app runs in a plain browser rather than inside Electron.
    electronAPI?: {
      // File chooser, offering the given file types (every file when none); the chosen path, null when cancelled.
      chooseFilePath: (chosenFileTypes?: ChosenFileType[]) => Promise<string | null>;
      // Directory chooser; the chosen path, null when cancelled.
      chooseDirectoryPath?: () => Promise<string | null>;
      // Shows a directory in the OS file manager; '' on success, else an error message.
      showDirectoryInFileManager?: (directoryPath: string) => Promise<string>;
      // Shows a file or folder in the OS file manager, selected in its directory; '' on success, else an error message.
      showItemInFileManager?: (itemPath: string) => Promise<string>;
      // Save dialog for an export: the dialog offers only savedFileType, so the name keeps its extension.
      saveFile?: (fileBytes: Uint8Array, suggestedFileName: string, savedFileType: SavedFileType) => Promise<SaveFileResult>;
      // Only available from Electron 29 onwards; guard before calling.
      getPathForFile?: (file: File) => string;
    };
  }
}
