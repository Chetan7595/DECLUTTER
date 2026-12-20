import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";

export interface Drive {
  name: string;
  mount: string;
  total: number;
  free: number;
  fileSystem: string;
  removable: boolean;
}

export interface CategoryStat {
  id: number;
  name: string;
  size: number;
  files: number;
}

export interface ScanSummary {
  root: string;
  totalSize: number;
  totalFiles: number;
  totalDirs: number;
  skippedDirs: number;
  durationMs: number;
  finishedAt: number;
  categories: CategoryStat[];
  candidateFiles: number;
  unused6mSize: number;
  unused6mFiles: number;
  cancelled: boolean;
}

export interface ScanProgress {
  files: number;
  bytes: number;
  dirs: number;
  current: string;
}

export interface FileItem {
  path: string;
  name: string;
  folder: string;
  size: number;
  modified: number;
  accessed: number;
  lastUsed: number;
  category: number;
  /** In a OneDrive folder: deleting it also deletes it from OneDrive. */
  inCloud: boolean;
}

export interface FoundPhone {
  name: string;
  addr: string;
}

export interface KnownPhone {
  name: string;
  fingerprint: string;
  addr: string;
}

export interface PhoneInfo {
  name: string;
  storage: { total: number; free: number };
}

export interface PhoneMedia {
  id: string;
  name: string;
  folder: string;
  size: number;
  modified: number;
  kind: "video" | "photo";
}

export interface PhoneProgress {
  done: number;
  total: number;
  bytes: number;
  totalBytes: number;
  current: string;
}

export interface PhoneMoveResult {
  copied: number;
  removed: number;
  failed: number;
  copiedBytes: number;
  freedOnPhone: number;
  folder: string;
  errors: string[];
}

export interface CloudRootStats {
  name: string;
  path: string;
  localSize: number;
  localFiles: number;
  onlineSize: number;
  onlineFiles: number;
  pinnedSize: number;
}

export interface CloudFile {
  path: string;
  name: string;
  folder: string;
  size: number;
  lastUsed: number;
  pinned: boolean;
}

export interface CloudOverview {
  roots: CloudRootStats[];
  files: CloudFile[];
}

export interface FolderEntry {
  name: string;
  path: string;
  size: number;
  files: number;
  isDir: boolean;
}

export interface FolderView {
  path: string;
  name: string;
  size: number;
  files: number;
  parent: string | null;
  entries: FolderEntry[];
}

export interface JunkCategory {
  id: string;
  name: string;
  description: string;
  size: number;
  files: number;
  recycle: boolean;
  needsAdmin: boolean;
  recommended: boolean;
}

export interface CleanResult {
  removed: number;
  failed: number;
  freed: number;
}

export interface DevFolder {
  path: string;
  project: string;
  projectName: string;
  tool: string;
  restore: string;
  size: number;
  files: number;
  lastActivity: number;
}

export interface EmptyFolder {
  path: string;
  name: string;
  modified: number;
}

export interface AlertSettings {
  lowStorage: boolean;
  thresholdPercent: number;
  lastAlertAt: number;
}

export interface DriveSpace {
  mount: string;
  total: number;
  free: number;
  removable: boolean;
}

export interface AlertsView {
  settings: AlertSettings;
  taskScheduled: boolean;
  drives: DriveSpace[];
}

export interface TrendSample {
  /** Days since 1970-01-01 (UTC). */
  day: number;
  mount: string;
  free: number;
  total: number;
}

export type Preview =
  | { kind: "image"; dataUrl: string }
  | { kind: "text"; text: string; truncated: boolean }
  | { kind: "none"; reason: string };

export interface HistoryEntry {
  time: number;
  action: string;
  files: number;
  bytes: number;
  failed: number;
  toRecycleBin: boolean;
}

export interface FileQuery {
  minSize: number;
  unusedDays?: number | null;
  category?: number | null;
  search?: string | null;
  limit: number;
}

/** True inside the desktop app; false in a plain browser, where demo data is used. */
export const isDesktop = typeof window !== "undefined" && "__TAURI_INTERNALS__" in window;

// Demo data is only loaded in the browser preview; the desktop app never downloads it.
const demo = () => import("./mock");

function call<T>(cmd: string, args?: Record<string, unknown>): Promise<T> {
  return isDesktop ? invoke<T>(cmd, args) : demo().then((m) => m.mockCall(cmd, args) as Promise<T>);
}

export function on<T>(event: string, cb: (payload: T) => void): Promise<() => void> {
  return isDesktop ? listen<T>(event, (e) => cb(e.payload)) : demo().then((m) => m.mockOn(event, cb as (p: unknown) => void));
}

export const api = {
  drives: () => call<Drive[]>("get_drives"),
  trend: () => call<TrendSample[]>("get_trend"),
  preview: (path: string) => call<Preview>("preview_file", { path }),
  startScan: (root: string) => call<void>("start_scan", { root }),
  cancel: () => call<void>("cancel_task"),
  summary: () => call<ScanSummary | null>("get_summary"),
  folder: (path?: string) => call<FolderView>("get_folder", { path: path ?? null }),
  files: (query: FileQuery) => call<FileItem[]>("query_files", { query }),
  duplicates: () => call<FileItem[][]>("find_duplicates"),
  junk: () => call<JunkCategory[]>("scan_junk"),
  cleanJunk: (ids: string[]) => call<CleanResult>("clean_junk", { ids }),
  recycle: (paths: string[], action: string) => call<CleanResult>("recycle_files", { paths, action }),
  devFolders: () => call<DevFolder[]>("find_dev_folders"),
  emptyFolders: () => call<EmptyFolder[]>("find_empty_folders"),
  removeDevFolders: (paths: string[]) => call<CleanResult>("remove_dev_folders", { paths }),
  removeEmptyFolders: (paths: string[]) => call<CleanResult>("remove_empty_folders", { paths }),
  alerts: () => call<AlertsView>("get_alerts"),
  setAlerts: (lowStorage: boolean, thresholdPercent: number) => call<AlertsView>("set_alerts", { lowStorage, thresholdPercent }),
  testNotification: () => call<void>("test_notification"),
  recycleBin: () => call<{ size: number; items: number }>("recycle_bin_info"),
  emptyRecycleBin: () => call<void>("empty_recycle_bin"),
  showInExplorer: (path: string) => call<void>("show_in_explorer", { path }),
  openRecycleBin: () => call<void>("open_recycle_bin"),
  /** Opens a Declutter release page in the browser (only this repository's pages are allowed). */
  openReleasePage: (url: string) =>
    isDesktop ? call<void>("open_release_page", { url }) : Promise.resolve(void window.open(url, "_blank", "noopener")),
  history: () => call<HistoryEntry[]>("get_history"),
  cloudOverview: () => call<CloudOverview>("cloud_overview"),
  /** Keeps files in OneDrive only, freeing their space on this PC. */
  makeOnlineOnly: (paths: string[]) => call<CleanResult>("make_online_only", { paths }),
  phoneFind: () => call<{ found: FoundPhone[]; known: KnownPhone[] }>("phone_find"),
  /** Waits until the phone's user taps Allow; the number to compare comes as a "phone-check" event. */
  phoneConnect: (addr: string, code: string | null) => call<PhoneInfo>("phone_connect", { addr, code }),
  phoneDisconnect: () => call<void>("phone_disconnect"),
  phoneStorage: () => call<{ total: number; free: number }>("phone_storage"),
  phoneMedia: () => call<PhoneMedia[]>("phone_media"),
  phoneThumb: (id: string) => call<string>("phone_thumb", { id }),
  phoneMove: (items: PhoneMedia[], remove: boolean) => call<PhoneMoveResult>("phone_move", { items, remove }),
  phoneCancel: () => call<void>("phone_cancel"),
  phoneForget: (fingerprint: string) => call<void>("phone_forget", { fingerprint }),
};
