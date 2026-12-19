import { useCallback, useEffect, useState } from "react";

declare const __APP_VERSION__: string;

/** The version of this build, from package.json. */
export const APP_VERSION = __APP_VERSION__;

const LATEST_API = "https://api.github.com/repos/Chetan7595/DECLUTTER/releases/latest";
const DAY_MS = 24 * 60 * 60 * 1000;
const KEY_ENABLED = "updateCheck";
const KEY_LAST = "updateCheckedAt";
const KEY_LATEST = "updateLatest";

export interface UpdateInfo {
  version: string;
  url: string;
}

/** True if version `a` is newer than `b` ("0.10.0" is newer than "0.9.2"). */
export function isNewer(a: string, b: string): boolean {
  const parts = (v: string) => v.replace(/^v/, "").split("-")[0].split(".").map((n) => parseInt(n, 10) || 0);
  const [x, y] = [parts(a), parts(b)];
  for (let i = 0; i < Math.max(x.length, y.length); i++) {
    const d = (x[i] ?? 0) - (y[i] ?? 0);
    if (d !== 0) return d > 0;
  }
  return false;
}

/**
 * Asks GitHub for the latest published release. Sends nothing about you or
 * your files: it's the same request a browser makes when opening the page.
 */
async function fetchLatest(): Promise<UpdateInfo> {
  const res = await fetch(LATEST_API, { headers: { Accept: "application/vnd.github+json" } });
  if (!res.ok) throw new Error(`GitHub answered ${res.status}`);
  const json = (await res.json()) as { tag_name?: string; html_url?: string };
  if (!json.tag_name || !json.html_url) throw new Error("Unexpected answer from GitHub");
  return { version: json.tag_name.replace(/^v/, ""), url: json.html_url };
}

function readLatest(): UpdateInfo | null {
  try {
    return JSON.parse(localStorage.getItem(KEY_LATEST) ?? "null");
  } catch {
    return null;
  }
}

export interface UpdateState {
  enabled: boolean;
  setEnabled: (on: boolean) => void;
  /** A newer release, if there is one. */
  update: UpdateInfo | null;
  checkedAt: number | null;
  checking: boolean;
  error: string | null;
  checkNow: () => Promise<void>;
}

/** Checks for a newer release at most once a day while switched on (the default). */
export function useUpdateCheck(): UpdateState {
  const [enabled, setEnabledState] = useState(() => localStorage.getItem(KEY_ENABLED) !== "off");
  const [latest, setLatest] = useState<UpdateInfo | null>(readLatest);
  const [checkedAt, setCheckedAt] = useState<number | null>(() => Number(localStorage.getItem(KEY_LAST)) || null);
  const [checking, setChecking] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const checkNow = useCallback(async () => {
    setChecking(true);
    setError(null);
    try {
      const info = await fetchLatest();
      const now = Date.now();
      localStorage.setItem(KEY_LATEST, JSON.stringify(info));
      localStorage.setItem(KEY_LAST, String(now));
      setLatest(info);
      setCheckedAt(now);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setChecking(false);
    }
  }, []);

  useEffect(() => {
    if (enabled && Date.now() - (checkedAt ?? 0) > DAY_MS) checkNow();
    // Only when switched on or at start; checkNow updates checkedAt itself.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [enabled]);

  const setEnabled = (on: boolean) => {
    localStorage.setItem(KEY_ENABLED, on ? "on" : "off");
    setEnabledState(on);
  };

  const update = enabled && latest && isNewer(latest.version, APP_VERSION) ? latest : null;
  return { enabled, setEnabled, update, checkedAt, checking, error, checkNow };
}
