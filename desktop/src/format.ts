export function bytes(n: number, digits = 1): string {
  if (!n) return "0 B";
  const units = ["B", "KB", "MB", "GB", "TB"];
  const i = Math.min(units.length - 1, Math.floor(Math.log(n) / Math.log(1024)));
  const v = n / Math.pow(1024, i);
  return `${v.toFixed(i === 0 ? 0 : v >= 100 ? 0 : digits)} ${units[i]}`;
}

export function num(n: number): string {
  return n.toLocaleString();
}

export function ago(secs: number): string {
  if (!secs) return "unknown";
  const d = (Date.now() / 1000 - secs) / 86400;
  if (d < 1) return "today";
  if (d < 2) return "yesterday";
  if (d < 31) return `${Math.floor(d)} days ago`;
  if (d < 365) {
    const m = Math.floor(d / 30.4);
    return m < 2 ? "a month ago" : `${m} months ago`;
  }
  const y = d / 365;
  return `${y < 2 ? "over a year" : `${Math.floor(y)} years`} ago`;
}

export function date(secs: number): string {
  return new Date(secs * 1000).toLocaleString(undefined, {
    day: "numeric",
    month: "short",
    year: "numeric",
    hour: "numeric",
    minute: "2-digit",
  });
}

/** One color per file category, same order as the Rust CATEGORY_NAMES. */
export const CATEGORY_COLORS = [
  "#e8590c", // videos
  "#2f9e44", // pictures
  "#ae3ec9", // music
  "#1c7ed6", // documents
  "#f59f00", // archives
  "#e64980", // installers
  "#0ca678", // code
  "#868e96", // apps & system files
  "#5c7cfa", // other
];

export const CATEGORY_SHORT = [
  "Videos",
  "Pictures",
  "Music",
  "Documents",
  "Archives",
  "Installers",
  "Code",
  "System",
  "Other",
];
