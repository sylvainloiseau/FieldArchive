export {};

/** The type of a file saved through the save dialog: its label and its extensions, without the dot. */
export interface SavedFileType {
  name: string;
  extensions: string[];
}

/** The answer of the save dialog. */
export interface SaveFileResult {
  success: boolean;
  canceled?: boolean;
  filePath?: string;
  error?: string;
}

declare global {
  interface Window {
    // Absent when the app runs in a plain browser rather than inside Electron.
    electronAPI?: {
      selectFile: () => Promise<string | null>;
      // Directory chooser; null when cancelled.
      selectDirectory?: () => Promise<string | null>;
      // Shows a directory in the OS file manager; '' on success, else an error message.
      openDirectory?: (dirPath: string) => Promise<string>;
      // Save dialog for an export: the dialog offers only fileType, so the name keeps its extension.
      saveFile?: (data: Uint8Array, suggestedName: string, fileType: SavedFileType) => Promise<SaveFileResult>;
      // Only available from Electron 29 onwards; guard before calling.
      getPathForFile?: (file: File) => string;
    };
  }
}
