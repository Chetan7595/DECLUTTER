import { useEffect, useState } from "react";
import { Cell, Pie, PieChart, ResponsiveContainer, Tooltip } from "recharts";
import { ArrowRight, Copy, FileClock, HardDrive, Radar, Sparkles, Square } from "lucide-react";
import { api, FolderView, JunkCategory } from "../api";
import { useStore } from "../store";
import { Bar, PageHeader, useUI } from "../components/ui";
import { bytes, CATEGORY_COLORS, num } from "../format";
import type { Page } from "../App";
import TrendCard from "../components/TrendCard";

export default function Home({ go }: { go: (p: Page) => void }) {
  const { drives, summary, scanning, progress, startScan, cancel, version } = useStore();
  const { toast } = useUI();
  const [junk, setJunk] = useState<JunkCategory[] | null>(null);
  const [top, setTop] = useState<FolderView | null>(null);

  useEffect(() => {
    api.junk().then(setJunk).catch(() => setJunk([]));
  }, [version]);
  useEffect(() => {
    if (summary) api.folder().then(setTop).catch(() => {});
  }, [summary, version]);

  const scan = (root: string) => startScan(root).catch((e) => toast("error", String(e)));
  const junkSize = junk?.filter((j) => !j.recycle).reduce((a, j) => a + j.size, 0) ?? 0;
  const freeable = junkSize + (summary?.unused6mSize ?? 0);
  const cats = summary ? [...summary.categories].filter((c) => c.size > 0).sort((a, b) => b.size - a.size) : [];

  return (
    <div className="animate-rise">
      <PageHeader
        title="Your PC at a glance"
        subtitle={
          summary
            ? `Last scan of ${summary.root}: ${num(summary.totalFiles)} files in ${(summary.durationMs / 1000).toFixed(1)} s${summary.cancelled ? " (stopped early)" : ""}`
            : "Pick a drive and scan it to see what's using your space."
        }
      />

      {/* Drives */}
      <div className="grid grid-cols-[repeat(auto-fill,minmax(300px,1fr))] gap-4 mb-6">
        {drives.map((d) => {
          const used = d.total - d.free;
          const ratio = d.total ? used / d.total : 0;
          const color = ratio > 0.9 ? "rgb(var(--bad))" : ratio > 0.75 ? "rgb(var(--warn))" : "rgb(var(--accent))";
          const isScanned = summary?.root.toLowerCase() === d.mount.toLowerCase();
          return (
            <div key={d.mount} className={`card p-5 ${isScanned ? "ring-2 ring-accent/40" : ""}`}>
              <div className="flex items-center gap-3">
                <div className="w-10 h-10 rounded-xl bg-panel border border-line grid place-items-center">
                  <HardDrive size={20} className="text-muted" />
                </div>
                <div className="flex-1 min-w-0">
                  <div className="font-semibold truncate">
                    {d.name || "Local Disk"} ({d.mount.replace(/\\$/, "")})
                  </div>
                  <div className="text-xs text-muted">
                    {d.fileSystem}
                    {d.removable ? " · removable" : ""}
                  </div>
                </div>
                <button className="btn-ghost h-8 px-3" disabled={scanning} onClick={() => scan(d.mount)}>
                  <Radar size={15} /> {isScanned ? "Rescan" : "Scan"}
                </button>
              </div>
              <Bar value={ratio} color={color} className="mt-4 h-2.5" />
              <div className="flex justify-between text-sm mt-2">
                <span className="text-muted">{bytes(used)} used</span>
                <span className="font-medium">{bytes(d.free)} free of {bytes(d.total, 0)}</span>
              </div>
            </div>
          );
        })}
      </div>

      <TrendCard />

      {scanning && (
        <div className="card p-6 mb-6 animate-rise">
          <div className="flex items-center justify-between">
            <div>
              <div className="text-lg font-semibold">Scanning your files…</div>
              <div className="text-muted text-sm">Nothing is changed or deleted while scanning.</div>
            </div>
            <button className="btn-ghost" onClick={cancel}>
              <Square size={14} /> Stop
            </button>
          </div>
          <div className="h-2 rounded-full bg-accent/15 mt-5 indeterminate" />
          <div className="grid grid-cols-3 gap-4 mt-5">
            <Stat label="Files found" value={num(progress?.files ?? 0)} />
            <Stat label="Folders" value={num(progress?.dirs ?? 0)} />
            <Stat label="Size counted" value={bytes(progress?.bytes ?? 0)} />
          </div>
          <div className="text-xs text-muted mt-4 truncate font-mono">{progress?.current}</div>
        </div>
      )}

      {!summary && !scanning && (
        <div className="card p-10 text-center">
          <div className="w-16 h-16 mx-auto rounded-2xl bg-gradient-to-br from-[#3b82f6] to-[#06b6d4] grid place-items-center shadow-lg">
            <Radar className="text-white" size={30} />
          </div>
          <h2 className="text-xl font-semibold mt-5">Start with a scan</h2>
          <p className="text-muted mt-1 max-w-md mx-auto">
            Declutter looks through the drive, measures every folder and finds files you haven't used in a long time. It only reads: nothing is deleted until you choose.
          </p>
          {drives[0] && (
            <button className="btn-primary mt-6 h-10 px-6" onClick={() => scan(drives[0].mount)}>
              Scan {drives[0].mount.replace(/\\$/, "")}
            </button>
          )}
        </div>
      )}

      {summary && !scanning && (
        <>
          {/* Hero */}
          <div className="card p-6 mb-6 bg-gradient-to-br from-accent/[.08] to-transparent">
            <div className="flex items-center justify-between flex-wrap gap-6">
              <div>
                <div className="text-sm text-muted">Space you could free up</div>
                <div className="text-5xl font-semibold tracking-tight mt-1">{junk ? bytes(freeable) : "…"}</div>
                <div className="text-sm text-muted mt-2">Junk files plus files untouched for 6 months or more. You review everything first.</div>
              </div>
            </div>
            <div className="grid grid-cols-3 gap-3 mt-6">
              <Action icon={<Sparkles size={18} />} title="Junk files" value={junk ? bytes(junkSize) : "Checking…"} onClick={() => go("cleanup")} />
              <Action
                icon={<FileClock size={18} />}
                title="Unused 6+ months"
                value={`${bytes(summary.unused6mSize)} · ${num(summary.unused6mFiles)} files`}
                onClick={() => go("files")}
              />
              <Action icon={<Copy size={18} />} title="Duplicate files" value="Find copies" onClick={() => go("dupes")} />
            </div>
          </div>

          <div className="grid grid-cols-[1.15fr_1fr] gap-6">
            {/* Categories */}
            <div className="card p-6">
              <h3 className="font-semibold">What's using the space</h3>
              <div className="flex items-center gap-6 mt-4">
                <div className="w-[170px] h-[170px] relative shrink-0">
                  <ResponsiveContainer>
                    <PieChart>
                      <Pie data={cats} dataKey="size" nameKey="name" innerRadius={56} outerRadius={82} paddingAngle={2} stroke="none" isAnimationActive>
                        {cats.map((c) => (
                          <Cell key={c.id} fill={CATEGORY_COLORS[c.id]} />
                        ))}
                      </Pie>
                      <Tooltip
                        formatter={(v) => bytes(Number(v))}
                        contentStyle={{ background: "rgb(var(--card))", border: "1px solid rgb(var(--line))", borderRadius: 10, color: "rgb(var(--ink))" }}
                        itemStyle={{ color: "rgb(var(--ink))" }}
                      />
                    </PieChart>
                  </ResponsiveContainer>
                  <div className="absolute inset-0 grid place-items-center pointer-events-none text-center">
                    <div>
                      <div className="text-lg font-semibold">{bytes(summary.totalSize)}</div>
                      <div className="text-xs text-muted">scanned</div>
                    </div>
                  </div>
                </div>
                <div className="flex-1 flex flex-col gap-2 min-w-0">
                  {cats.map((c) => (
                    <div key={c.id} className="flex items-center gap-2 text-sm">
                      <span className="w-2.5 h-2.5 rounded-full shrink-0" style={{ background: CATEGORY_COLORS[c.id] }} />
                      <span className="truncate flex-1">{c.name}</span>
                      <span className="text-muted tabular-nums">{bytes(c.size)}</span>
                    </div>
                  ))}
                </div>
              </div>
            </div>

            {/* Biggest folders */}
            <div className="card p-6">
              <div className="flex items-center justify-between">
                <h3 className="font-semibold">Biggest folders</h3>
                <button className="text-sm text-accent hover:underline flex items-center gap-1" onClick={() => go("map")}>
                  Space map <ArrowRight size={14} />
                </button>
              </div>
              <div className="flex flex-col gap-3.5 mt-4">
                {top?.entries.slice(0, 6).map((e) => (
                  <div key={e.path + e.isDir}>
                    <div className="flex justify-between text-sm">
                      <span className="truncate">{e.name}</span>
                      <span className="text-muted tabular-nums">{bytes(e.size)}</span>
                    </div>
                    <Bar value={top.size ? e.size / top.size : 0} className="mt-1.5 h-1.5" />
                  </div>
                ))}
              </div>
            </div>
          </div>
        </>
      )}
    </div>
  );
}

function Stat({ label, value }: { label: string; value: string }) {
  return (
    <div className="rounded-xl bg-panel border border-line p-3">
      <div className="text-xs text-muted">{label}</div>
      <div className="text-lg font-semibold tabular-nums mt-0.5">{value}</div>
    </div>
  );
}

function Action({ icon, title, value, onClick }: { icon: React.ReactNode; title: string; value: string; onClick: () => void }) {
  return (
    <button onClick={onClick} className="group text-left rounded-xl bg-card border border-line p-4 hover:border-accent/50 hover:shadow-md transition">
      <div className="flex items-center justify-between">
        <div className="w-9 h-9 rounded-lg bg-accent/10 text-accent grid place-items-center">{icon}</div>
        <ArrowRight size={16} className="text-muted group-hover:text-accent group-hover:translate-x-0.5 transition" />
      </div>
      <div className="font-medium mt-3">{title}</div>
      <div className="text-sm text-muted">{value}</div>
    </button>
  );
}
