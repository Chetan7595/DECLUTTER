import { isLinux } from "./platform";

// Demo data so the interface can be previewed in a normal browser.
// The desktop app never uses this file's data: it talks to the Rust backend.

const GB = 1024 ** 3;
const MB = 1024 ** 2;
const now = Math.floor(Date.now() / 1000);
const day = 86400;
let alerts = { lowStorage: false, thresholdPercent: 10, lastAlertAt: 0 };

const listeners: Record<string, ((p: unknown) => void)[]> = {};
function emit(event: string, payload: unknown) {
  (listeners[event] || []).forEach((cb) => cb(payload));
}
export function mockOn(event: string, cb: (p: unknown) => void): Promise<() => void> {
  (listeners[event] ||= []).push(cb);
  return Promise.resolve(() => {
    listeners[event] = listeners[event].filter((c) => c !== cb);
  });
}

const tree: Record<string, { size: number; files: number; children: string[]; own?: number }> = {
  "C:\\": { size: 0, files: 0, children: ["C:\\Users", "C:\\Windows", "C:\\Program Files", "C:\\Program Files (x86)", "C:\\ProgramData"], own: 6.2 * GB },
  "C:\\Users": { size: 0, files: 0, children: ["C:\\Users\\me"] },
  "C:\\Users\\me": { size: 0, files: 0, children: ["C:\\Users\\me\\Videos", "C:\\Users\\me\\Downloads", "C:\\Users\\me\\Pictures", "C:\\Users\\me\\Documents", "C:\\Users\\me\\AppData", "C:\\Users\\me\\Music"] },
  "C:\\Users\\me\\Videos": { size: 41 * GB, files: 212, children: [] },
  "C:\\Users\\me\\Downloads": { size: 23 * GB, files: 1840, children: [] },
  "C:\\Users\\me\\Pictures": { size: 18 * GB, files: 9231, children: [] },
  "C:\\Users\\me\\Documents": { size: 9.4 * GB, files: 5122, children: [] },
  "C:\\Users\\me\\AppData": { size: 27 * GB, files: 88120, children: [] },
  "C:\\Users\\me\\Music": { size: 4.1 * GB, files: 812, children: [] },
  "C:\\Windows": { size: 31 * GB, files: 210331, children: [] },
  "C:\\Program Files": { size: 22 * GB, files: 61200, children: [] },
  "C:\\Program Files (x86)": { size: 8.7 * GB, files: 24100, children: [] },
  "C:\\ProgramData": { size: 5.3 * GB, files: 15400, children: [] },
};
function total(p: string): { size: number; files: number } {
  const n = tree[p];
  let size = n.children.length ? 0 : n.size;
  let files = n.children.length ? 0 : n.files;
  size += n.own || 0;
  for (const c of n.children) {
    const t = total(c);
    size += t.size;
    files += t.files;
  }
  return { size, files };
}

const names = [
  ["Holiday 2022 full.mp4", "C:\\Users\\me\\Videos", 0, 6.8 * GB, 610],
  ["Screen recording 03.mkv", "C:\\Users\\me\\Videos", 0, 3.1 * GB, 420],
  ["Windows11_23H2.iso", "C:\\Users\\me\\Downloads", 4, 5.9 * GB, 400],
  ["ubuntu-22.04-desktop.iso", "C:\\Users\\me\\Downloads", 4, 4.7 * GB, 700],
  ["Project backup.zip", "C:\\Users\\me\\Documents", 4, 2.2 * GB, 260],
  ["Wedding raw footage.mov", "C:\\Users\\me\\Videos", 0, 9.4 * GB, 900],
  ["AndroidStudio-setup.exe", "C:\\Users\\me\\Downloads", 5, 1.1 * GB, 300],
  ["Photos export.zip", "C:\\Users\\me\\Pictures", 4, 1.6 * GB, 120],
  ["Lecture 12.mp4", "C:\\Users\\me\\Videos", 0, 880 * MB, 230],
  ["Thesis final v7.docx", "C:\\Users\\me\\Documents", 3, 48 * MB, 15],
  ["IMG_4471.HEIC", "C:\\Users\\me\\Pictures", 1, 4.2 * MB, 820],
  ["Album - live.flac", "C:\\Users\\me\\Music", 2, 410 * MB, 1100],
  ["node-v18-x64.msi", "C:\\Users\\me\\Downloads", 5, 31 * MB, 500],
  ["Tax return 2023.pdf", "C:\\Users\\me\\Documents", 3, 3.2 * MB, 380],
  ["vs_buildtools.exe", "C:\\Users\\me\\Downloads", 5, 4.1 * MB, 2],
  ["Trip to the hills.mp4", "C:\\Users\\me\\OneDrive\\Videos", 0, 2.3 * GB, 400],
] as const;
const files = names.map(([name, folder, category, size, age]) => ({
  path: `${folder}\\${name}`,
  name,
  folder,
  size,
  category,
  modified: now - age * day,
  accessed: now - age * day,
  lastUsed: now - age * day,
  inCloud: folder.includes("\\OneDrive"),
}));

let scanned = false;
let cloudLocal = 7.4 * GB;
let phonePaired = false;
const phoneFree = 9.6 * GB;
const phoneMoved = new Set<string>();
const phoneMedia = [
  ["v1", "VID_20240812_183012.mp4", "/storage/emulated/0/DCIM/Camera", 3.8 * GB, 120, "video"],
  ["v2", "VID_20231224_201544.mp4", "/storage/emulated/0/DCIM/Camera", 2.1 * GB, 360, "video"],
  ["v3", "Screen_Recording_2025.mp4", "/storage/emulated/0/Movies", 1.2 * GB, 40, "video"],
  ["v4", "VID-20250101-WA0003.mp4", "/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video", 410 * MB, 300, "video"],
  ["p5", "PXL_20250630_101233.jpg", "/storage/emulated/0/DCIM/Camera", 14 * MB, 170, "photo"],
  ["p6", "PXL_20250630_101240.jpg", "/storage/emulated/0/DCIM/Camera", 13 * MB, 170, "photo"],
  ["p7", "IMG_20240101_000512.jpg", "/storage/emulated/0/DCIM/Camera", 8.2 * MB, 350, "photo"],
  ["p8", "Screenshot_2025-02-11.png", "/storage/emulated/0/Pictures/Screenshots", 2.4 * MB, 310, "photo"],
].map(([id, name, folder, size, age, kind]) => ({ id, name, folder, size, modified: now - (age as number) * day, kind }));
const cloudFreed = new Set<string>();
const history = [
  { time: now - 3 * day, action: "Junk cleanup (user-temp, browser-cache)", files: 4120, bytes: 2.3 * GB, failed: 12, toRecycleBin: false },
  { time: now - 9 * day, action: "Unused files", files: 6, bytes: 11.2 * GB, failed: 0, toRecycleBin: true },
];

function summary() {
  const t = total("C:\\");
  return {
    root: "C:\\",
    totalSize: t.size,
    totalFiles: t.files,
    totalDirs: 48211,
    skippedDirs: 14,
    durationMs: 8400,
    finishedAt: now,
    categories: [
      [0, "Videos", 44 * GB, 380],
      [1, "Pictures", 17 * GB, 9800],
      [2, "Music", 4 * GB, 830],
      [3, "Documents", 6.1 * GB, 5400],
      [4, "Archives & disk images", 19 * GB, 310],
      [5, "Installers & apps", 7.5 * GB, 920],
      [6, "Code & developer files", 9.2 * GB, 120000],
      [7, "Windows & programs", 67 * GB, 311000],
      [8, "Other", 31 * GB, 40000],
    ].map(([id, name, size, files]) => ({ id, name, size, files })),
    candidateFiles: files.length,
    unused6mSize: files.filter((f) => f.lastUsed < now - 182 * day).reduce((a, f) => a + f.size, 0),
    unused6mFiles: files.filter((f) => f.lastUsed < now - 182 * day).length,
    cancelled: false,
  };
}

const wait = (ms: number) => new Promise((r) => setTimeout(r, ms));

/** Free space on the demo C: drive; grows when the demo "removes" files. */
let demoFreeC = 61 * GB;

export async function mockCall(cmd: string, args: any = {}): Promise<unknown> {
  await wait(120);
  switch (cmd) {
    case "get_drives":
      if (isLinux)
        return [
          { name: "System", mount: "/", total: 476 * GB, free: demoFreeC, fileSystem: "ext4", removable: false },
          { name: "data", mount: "/mnt/data", total: 931 * GB, free: 402 * GB, fileSystem: "ext4", removable: false },
        ];
      return [
        { name: "Windows", mount: "C:\\", total: 476 * GB, free: demoFreeC, fileSystem: "NTFS", removable: false },
        { name: "Data", mount: "D:\\", total: 931 * GB, free: 402 * GB, fileSystem: "NTFS", removable: false },
      ];
    case "start_scan": {
      (async () => {
        const steps = 24;
        for (let i = 1; i <= steps; i++) {
          await wait(110);
          emit("scan-progress", {
            files: i * 21000,
            bytes: i * 8.1 * GB,
            dirs: i * 2000,
            current: ["C:\\Users\\me\\AppData\\Local\\Packages", "C:\\Windows\\WinSxS\\amd64_microsoft", "C:\\Users\\me\\Pictures\\2023\\Trip"][i % 3],
          });
        }
        scanned = true;
        emit("scan-complete", summary());
      })();
      return;
    }
    case "get_summary":
      return scanned ? summary() : null;
    case "get_folder": {
      const p = args.path || "C:\\";
      const n = tree[p] || { size: 0, files: 0, children: [] };
      const t = tree[p] ? total(p) : { size: 0, files: 0 };
      const entries = n.children.map((c) => ({ name: c.split("\\").pop(), path: c, ...total(c), isDir: true }));
      if (n.own) entries.push({ name: "Files in this folder", path: p, size: n.own, files: 4, isDir: false });
      entries.sort((a, b) => b.size - a.size);
      const parent = p === "C:\\" ? null : p.substring(0, p.lastIndexOf("\\")) || "C:\\";
      return { path: p, name: p.split("\\").pop() || p, size: t.size, files: t.files, parent: parent === "C:" ? "C:\\" : parent, entries };
    }
    case "query_files": {
      const q = args.query;
      return files
        .filter((f) => f.size >= q.minSize)
        .filter((f) => !q.unusedDays || f.lastUsed < now - q.unusedDays * day)
        .filter((f) => q.category == null || f.category === q.category)
        .filter((f) => !q.search || f.path.toLowerCase().includes(q.search.toLowerCase()))
        .sort((a, b) => b.size - a.size);
    }
    case "find_duplicates": {
      for (let i = 1; i <= 10; i++) {
        await wait(90);
        emit("dup-progress", [i, 10]);
      }
      const mk = (path: string, size: number, age: number, category: number) => ({
        path, name: path.split("\\").pop(), folder: path.substring(0, path.lastIndexOf("\\")),
        size, category, modified: now - age * day, accessed: now - age * day, lastUsed: now - age * day,
        inCloud: path.includes("\\OneDrive\\"),
      });
      return [
        [mk("C:\\Users\\me\\Videos\\Wedding raw footage.mov", 9.4 * GB, 900, 0), mk("C:\\Users\\me\\Downloads\\Wedding raw footage (1).mov", 9.4 * GB, 600, 0)],
        [mk("C:\\Users\\me\\Downloads\\Windows11_23H2.iso", 5.9 * GB, 400, 4), mk("C:\\Users\\me\\Documents\\ISO\\Windows11_23H2.iso", 5.9 * GB, 390, 4)],
        [mk("C:\\Users\\me\\Pictures\\Lecture notes.pdf", 220 * MB, 300, 3), mk("C:\\Users\\me\\OneDrive\\Documents\\Lecture notes.pdf", 220 * MB, 280, 3)],
        [mk("C:\\Users\\me\\Pictures\\Photos export.zip", 1.6 * GB, 120, 4), mk("C:\\Users\\me\\Downloads\\Photos export.zip", 1.6 * GB, 118, 4), mk("C:\\Users\\me\\Desktop\\Photos export - Copy.zip", 1.6 * GB, 100, 4)],
      ];
    }
    case "scan_junk":
      await wait(500);
      return [
        { id: "user-temp", name: "Temporary files", description: "Leftovers that apps put in your Temp folder. Files used in the last 24 hours are kept.", size: 3.4 * GB, files: 18233, recycle: false, needsAdmin: false, recommended: true },
        { id: "browser-cache", name: "Browser cache", description: "Cached web pages and images from Chrome, Edge and Brave. Close your browser first for the best result.", size: 1.9 * GB, files: 9120, recycle: false, needsAdmin: false, recommended: true },
        { id: "crash-dumps", name: "Crash reports", description: "Memory dumps and error reports saved when apps crashed.", size: 640 * MB, files: 23, recycle: false, needsAdmin: false, recommended: true },
        { id: "windows-temp", name: "Windows temporary files", description: "Temporary files Windows keeps in C:\\Windows\\Temp. Some need administrator rights and will be skipped.", size: 820 * MB, files: 412, recycle: false, needsAdmin: true, recommended: true },
        { id: "update-cache", name: "Windows Update downloads", description: "Update packages that were already installed. Needs administrator rights.", size: 2.7 * GB, files: 310, recycle: false, needsAdmin: true, recommended: false },
        { id: "dev-caches", name: "Developer caches", description: "Packages downloaded by npm, pip, Yarn, NuGet, Cargo and Go, and Go's build cache. They are downloaded again the next time a project needs them. Files used in the last 7 days are kept.", size: 4.2 * GB, files: 61230, recycle: false, needsAdmin: false, recommended: false },
        { id: "old-installers", name: "Old installers in Downloads", description: "Setup files and archives in Downloads older than 30 days. These go to the Recycle Bin so you can get them back.", size: 12.1 * GB, files: 17, recycle: true, needsAdmin: false, recommended: false },
      ];
    case "find_dev_folders": {
      await wait(300);
      const mk = (project: string, folder: string, tool: string, restore: string, size: number, files: number, age: number) => ({
        path: `${project}\\${folder}`, project, projectName: project.split("\\").pop(), tool, restore, size, files, lastActivity: now - age * day,
      });
      return [
        mk("D:\\Projects\\old-shop", "node_modules", "Node.js", "npm install", 1.4 * GB, 182_000, 400),
        mk("D:\\Projects\\game-engine", "target", "Rust", "cargo build", 6.8 * GB, 21_400, 210),
        mk("C:\\Users\\me\\source\\Invoices", "obj", ".NET", "dotnet build", 220 * MB, 830, 640),
        mk("D:\\Projects\\declutter", "node_modules", "Node.js", "npm install", 380 * MB, 41_000, 2),
      ].sort((a, b) => b.size - a.size);
    }
    case "get_alerts":
    case "set_alerts": {
      if (cmd === "set_alerts") {
        await wait(400);
        alerts = { ...alerts, lowStorage: Boolean(args?.lowStorage), thresholdPercent: Number(args?.thresholdPercent) };
      }
      return {
        settings: alerts,
        taskScheduled: alerts.lowStorage,
        drives: [
          { mount: "C:\\", total: 476 * GB, free: 38 * GB, removable: false },
          { mount: "D:\\", total: 931 * GB, free: 412 * GB, removable: false },
          { mount: "E:\\", total: 58 * GB, free: 2 * GB, removable: true },
        ],
      };
    }
    case "test_notification":
      return null;
    case "find_empty_folders":
      await wait(200);
      return [
        { path: "C:\\Users\\me\\Documents\\New folder", name: "New folder", modified: now - 300 * day },
        { path: "C:\\Users\\me\\Pictures\\Old exports\\2019", name: "2019", modified: now - 1500 * day },
        { path: "D:\\Backups\\phone\\empty", name: "empty", modified: now - 90 * day },
      ];
    case "remove_dev_folders":
    case "remove_empty_folders":
    case "clean_junk":
    case "recycle_files":
      await wait(700);
      // Only permanent removals free space; the Recycle Bin keeps it.
      if (cmd !== "recycle_files") demoFreeC += 2.4 * GB;
      return { removed: 42, failed: 1, freed: 2.4 * GB };
    case "get_trend": {
      const today = Math.floor(Date.now() / 86_400_000);
      const out = [];
      for (let i = 29; i >= 0; i--) {
        const c = 75 * GB - (29 - i) * 0.55 * GB + (i < 12 ? 9 * GB : 0);
        out.push({ day: today - i, mount: "C:\\", free: i === 0 ? demoFreeC : c, total: 476 * GB });
        out.push({ day: today - i, mount: "D:\\", free: 410 * GB - (29 - i) * 0.3 * GB, total: 931 * GB });
      }
      return out;
    }
    case "preview_file": {
      const name: string = args.path ?? "";
      if (/\.(jpe?g|png|gif|webp)$/i.test(name)) {
        const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="640" height="420"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#3b82f6"/><stop offset="1" stop-color="#06b6d4"/></linearGradient></defs><rect width="640" height="420" fill="url(#g)"/><circle cx="500" cy="110" r="52" fill="#fde68a"/><path d="M0 330 L170 200 L300 300 L420 210 L640 360 L640 420 L0 420Z" fill="#0f766e"/></svg>`;
        return { kind: "image", dataUrl: "data:image/svg+xml;base64," + btoa(svg) };
      }
      if (/\.(txt|log|csv|json|md)$/i.test(name)) {
        return { kind: "text", text: "2024-03-01 10:22:13 INFO  Backup started\n2024-03-01 10:22:14 INFO  Copying 1,204 files\n2024-03-01 10:31:40 INFO  Backup finished\n", truncated: false };
      }
      return { kind: "none", reason: "There's no preview for this type of file." };
    }
    case "cloud_overview": {
      await wait(600);
      const od = "C:\\Users\\me\\OneDrive";
      const f = (name: string, folder: string, size: number, age: number, pinned = false) => ({
        path: `${od}\\${folder}\\${name}`, name, folder: `${od}\\${folder}`, size, lastUsed: now - age * day, pinned,
      });
      return {
        roots: [{ name: "OneDrive", path: od, localSize: cloudLocal, localFiles: 10_420, onlineSize: 38 * GB, onlineFiles: 23_404, pinnedSize: 1.2 * GB }],
        files: [
          f("Trip to the hills.mp4", "Videos", 2.3 * GB, 400),
          f("Phone backup 2021.zip", "Documents\\Backups", 1.8 * GB, 700),
          f("Thesis recordings.m4a", "Documents\\Thesis", 640 * MB, 20, true),
          f("Family album.pdf", "Pictures", 410 * MB, 150),
          f("Lecture notes.pdf", "Documents", 220 * MB, 280),
          f("Budget 2026.xlsx", "Documents", 12 * MB, 3),
        ].filter((x) => !cloudFreed.has(x.path)),
      };
    }
    case "make_online_only": {
      await wait(500);
      const paths: string[] = args.paths;
      paths.forEach((p) => cloudFreed.add(p));
      const freed = paths.length * 700 * MB;
      cloudLocal -= freed;
      demoFreeC += freed;
      return { removed: paths.length, failed: 0, freed };
    }
    case "phone_find":
      await wait(900);
      return { found: [{ name: "Pixel 8", addr: "192.168.1.23:47231" }], known: phonePaired ? [{ name: "Pixel 8", fingerprint: "ab".repeat(32), addr: "192.168.1.23:47231" }] : [] };
    case "phone_connect":
      if (!phonePaired && !args.code) throw "Enter the pairing code shown on the phone.";
      await wait(300);
      emit("phone-check", "4821");
      await wait(2500);
      phonePaired = true;
      return { name: "Pixel 8", storage: { total: 128 * GB, free: phoneFree } };
    case "phone_storage":
      return { total: 128 * GB, free: phoneFree };
    case "phone_media":
      await wait(400);
      return phoneMedia.filter((m) => !phoneMoved.has(String(m.id)));
    case "phone_thumb": {
      const hue = (parseInt(String(args.id).slice(1)) * 47) % 360;
      const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="96" height="96"><rect width="96" height="96" fill="hsl(${hue},55%,45%)"/><circle cx="70" cy="28" r="12" fill="hsl(${hue},80%,80%)"/><path d="M0 80 L30 50 L55 72 L75 56 L96 76 L96 96 L0 96Z" fill="hsl(${hue},45%,28%)"/></svg>`;
      return "data:image/svg+xml;base64," + btoa(svg);
    }
    case "phone_move": {
      const items: { id: string; size: number }[] = args.items;
      const totalBytes = items.reduce((a, i) => a + i.size, 0);
      let bytes = 0;
      for (let i = 0; i < items.length; i++) {
        for (let k = 1; k <= 5; k++) {
          await wait(120);
          emit("phone-progress", { done: i, total: items.length, bytes: bytes + (items[i].size * k) / 5, totalBytes, current: "file" });
        }
        bytes += items[i].size;
        if (args.remove) phoneMoved.add(items[i].id);
      }
      return { copied: items.length, removed: args.remove ? items.length : 0, failed: 0, copiedBytes: totalBytes, freedOnPhone: args.remove ? totalBytes : 0, folder: "C:\\Users\\me\\Pictures\\From phone\\Pixel 8", errors: [] };
    }
    case "phone_disconnect":
    case "phone_cancel":
    case "phone_forget":
      return null;
    case "recycle_bin_info":
      return { size: 3.2 * GB, items: 128 };
    case "get_history":
      return history;
    default:
      return null;
  }
}
