import { lazy, Suspense, useEffect, useState } from "react";
import { Braces, Cloud as CloudIcon, Copy, Download, FileClock, History as HistoryIcon, LayoutDashboard, Map, Monitor, Moon, Settings as SettingsIcon, Smartphone, Sparkles, Sun } from "lucide-react";
import Home from "./pages/Home";

// Home opens first; the other pages load the first time they are opened.
const SpaceMap = lazy(() => import("./pages/SpaceMap"));
const Cleanup = lazy(() => import("./pages/Cleanup"));
const Files = lazy(() => import("./pages/Files"));
const Duplicates = lazy(() => import("./pages/Duplicates"));
const Projects = lazy(() => import("./pages/Projects"));
const Settings = lazy(() => import("./pages/Settings"));
const History = lazy(() => import("./pages/History"));
const Cloud = lazy(() => import("./pages/Cloud"));
const Phone = lazy(() => import("./pages/Phone"));
import { useStore } from "./store";
import { api, isDesktop } from "./api";
import { useUpdateCheck } from "./update";
import { isLinux } from "./platform";

export type Page = "home" | "map" | "cleanup" | "files" | "dupes" | "projects" | "cloud" | "phone" | "history" | "settings";

const NAV: { id: Page; label: string; icon: typeof Map }[] = [
  { id: "home", label: "Home", icon: LayoutDashboard },
  { id: "map", label: "Space map", icon: Map },
  { id: "cleanup", label: "Junk cleanup", icon: Sparkles },
  { id: "files", label: "Large & unused files", icon: FileClock },
  { id: "dupes", label: "Duplicates", icon: Copy },
  { id: "projects", label: "Projects & folders", icon: Braces },
  // OneDrive's "online-only" files exist only on Windows.
  ...(isLinux ? [] : [{ id: "cloud" as const, label: "OneDrive", icon: CloudIcon }]),
  { id: "phone", label: "Phone", icon: Smartphone },
  { id: "history", label: "History", icon: HistoryIcon },
  { id: "settings", label: "Settings", icon: SettingsIcon },
];

type Theme = "system" | "light" | "dark";

function useTheme() {
  const [theme, setTheme] = useState<Theme>(() => {
    try {
      return (localStorage.getItem("theme") as Theme) || "system";
    } catch {
      return "system";
    }
  });
  useEffect(() => {
    const mq = window.matchMedia("(prefers-color-scheme: dark)");
    const apply = () => document.documentElement.classList.toggle("dark", theme === "dark" || (theme === "system" && mq.matches));
    apply();
    mq.addEventListener("change", apply);
    try {
      localStorage.setItem("theme", theme);
    } catch {
      /* storage unavailable */
    }
    return () => mq.removeEventListener("change", apply);
  }, [theme]);
  return [theme, setTheme] as const;
}

export default function App() {
  const [page, setPage] = useState<Page>("home");
  const [theme, setTheme] = useTheme();
  const { scanning, progress } = useStore();
  const updates = useUpdateCheck();

  return (
    <div className="h-full flex">
      <aside className="w-[250px] shrink-0 bg-panel border-r border-line flex flex-col p-3">
        <div className="flex items-center gap-2.5 px-3 pt-3 pb-6">
          <div className="w-9 h-9 rounded-xl bg-gradient-to-br from-[#3b82f6] to-[#06b6d4] grid place-items-center shadow-md">
            <Sparkles size={18} className="text-white" />
          </div>
          <div>
            <div className="font-semibold leading-tight">Declutter</div>
            <div className="text-xs text-muted">Keep your PC light</div>
          </div>
        </div>
        <nav className="flex flex-col gap-0.5">
          {NAV.map(({ id, label, icon: Icon }) => {
            const active = page === id;
            return (
              <button
                key={id}
                onClick={() => setPage(id)}
                className={`relative flex items-center gap-3 h-10 px-3 rounded-lg text-left transition ${
                  active ? "bg-card shadow-sm font-medium" : "text-muted hover:bg-card/60 hover:text-ink"
                }`}
              >
                {active && <span className="absolute left-0 top-2.5 bottom-2.5 w-[3px] rounded-full bg-accent" />}
                <Icon size={18} className={active ? "text-accent" : ""} />
                {label}
              </button>
            );
          })}
        </nav>

        {scanning && (
          <button onClick={() => setPage("home")} className="mt-4 mx-1 p-3 rounded-xl bg-accent/10 text-left">
            <div className="text-xs font-medium text-accent">Scanning…</div>
            <div className="text-xs text-muted mt-0.5">{(progress?.files ?? 0).toLocaleString()} files so far</div>
            <div className="h-1 rounded-full bg-accent/20 mt-2 indeterminate" />
          </button>
        )}

        <div className="mt-auto">
          {updates.update && (
            <button
              onClick={() => api.openReleasePage(updates.update!.url)}
              className="w-[calc(100%-0.5rem)] mx-1 mb-3 p-3 rounded-xl bg-accent/10 text-left hover:bg-accent/15 transition"
            >
              <div className="flex items-center gap-2 text-xs font-medium text-accent">
                <Download size={14} /> Declutter {updates.update.version} is available
              </div>
              <div className="text-xs text-muted mt-0.5">Open the download page</div>
            </button>
          )}
          {!isDesktop && (
            <div className="mx-1 mb-3 p-3 rounded-xl border border-warn/40 text-xs text-muted">
              Browser preview with demo data. The desktop app scans your real files.
            </div>
          )}
          <div className="flex p-1 rounded-lg bg-card border border-line mx-1">
            {([
              ["system", Monitor],
              ["light", Sun],
              ["dark", Moon],
            ] as const).map(([t, Icon]) => (
              <button
                key={t}
                title={`${t[0].toUpperCase()}${t.slice(1)} theme`}
                onClick={() => setTheme(t)}
                className={`flex-1 h-7 rounded-md grid place-items-center transition ${theme === t ? "bg-accent/15 text-accent" : "text-muted hover:text-ink"}`}
              >
                <Icon size={15} />
              </button>
            ))}
          </div>
        </div>
      </aside>

      <main className="flex-1 overflow-y-auto">
        <div className="max-w-[1100px] mx-auto px-8 py-8" key={page}>
          <Suspense fallback={null}>
            {page === "home" && <Home go={setPage} />}
            {page === "map" && <SpaceMap go={setPage} />}
            {page === "cleanup" && <Cleanup />}
            {page === "files" && <Files go={setPage} />}
            {page === "dupes" && <Duplicates go={setPage} />}
            {page === "projects" && <Projects go={setPage} />}
            {page === "history" && <History />}
            {page === "cloud" && <Cloud />}
            {page === "phone" && <Phone />}
            {page === "settings" && <Settings updates={updates} />}
          </Suspense>
        </div>
      </main>
    </div>
  );
}
