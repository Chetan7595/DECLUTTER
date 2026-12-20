/**
 * Which system the app runs on, and the words that differ. The Linux app
 * runs in WebKitGTK, whose user agent says Linux. The browser preview can try
 * the Linux wording with `?os=linux`.
 */
export const isLinux =
  new URLSearchParams(location.search).get("os") === "linux" || (/Linux/.test(navigator.userAgent) && !/Android/.test(navigator.userAgent));

/** Where deleted files wait until they're emptied. */
export const BIN = isLinux ? "Trash" : "Recycle Bin";
/** Tooltip for buttons that show a file in the file manager. */
export const SHOW_IN = isLinux ? "Show in file manager" : "Show in File Explorer";
export const OPEN_IN = isLinux ? "Open in file manager" : "Open in Explorer";
export const SYSTEM = isLinux ? "Linux" : "Windows";
