import { useEffect, useMemo, useState } from "react";
import { Area, AreaChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { TrendingDown, TrendingUp } from "lucide-react";
import { api, TrendSample } from "../api";
import { useStore } from "../store";
import { bytes } from "../format";

const DAYS = 30;
const LINE_COLORS = ["rgb(var(--accent))", "#10b981", "#f59e0b", "#8b5cf6", "#ef4444"];
const GB = 1024 ** 3;

const label = (day: number) =>
  new Date(day * 86_400_000).toLocaleDateString(undefined, { day: "numeric", month: "short", timeZone: "UTC" });

/** Free space per fixed drive over the last 30 days. Declutter notes it once a day. */
export default function TrendCard() {
  const { drives } = useStore();
  const [samples, setSamples] = useState<TrendSample[] | null>(null);

  // Reload after each drive refresh: today's point moves after a clean-up.
  useEffect(() => {
    api.trend().then(setSamples).catch(() => setSamples([]));
  }, [drives]);

  const { rows, mounts, changes } = useMemo(() => {
    const list = samples ?? [];
    const today = list.reduce((m, s) => Math.max(m, s.day), 0);
    const recent = list.filter((s) => s.day > today - DAYS);
    const mounts = [...new Set(recent.map((s) => s.mount))].sort();
    const byDay = new Map<number, Record<string, number>>();
    for (const s of recent) byDay.set(s.day, { ...(byDay.get(s.day) ?? { day: s.day }), [s.mount]: s.free / GB });
    const rows = [...byDay.values()].sort((a, b) => a.day - b.day);
    const changes = mounts.map((m) => {
      const own = recent.filter((s) => s.mount === m);
      return { mount: m, first: own[0], last: own[own.length - 1] };
    });
    return { rows, mounts, changes };
  }, [samples]);

  if (samples === null) return null;

  return (
    <div className="card p-6 mb-6">
      <div className="flex items-start justify-between gap-4 flex-wrap">
        <div>
          <div className="text-lg font-semibold">Free space, last {DAYS} days</div>
          <div className="text-sm text-muted">Declutter notes each drive's free space once a day.</div>
        </div>
        <div className="flex gap-4 flex-wrap">
          {changes
            .filter((c) => c.first && c.last && c.first.day !== c.last.day)
            .map((c) => {
              const diff = c.last.free - c.first.free;
              const up = diff >= 0;
              return (
                <div key={c.mount} className="text-sm flex items-center gap-1.5">
                  {up ? <TrendingUp size={16} className="text-good" /> : <TrendingDown size={16} className="text-warn" />}
                  <span className="font-medium">{c.mount.replace(/\\$/, "")}</span>
                  <span className={up ? "text-good" : "text-warn"}>
                    {up ? "+" : "−"}
                    {bytes(Math.abs(diff))}
                  </span>
                  <span className="text-muted">since {label(c.first.day)}</span>
                </div>
              );
            })}
        </div>
      </div>
      {rows.length < 2 ? (
        <div className="text-sm text-muted mt-4">The chart appears after a second day.</div>
      ) : (
        <div className={`grid gap-6 mt-4 ${mounts.length > 1 ? "lg:grid-cols-2" : ""}`}>
          {mounts.map((m, i) => (
            <DriveChart key={m} mount={m} rows={rows} color={LINE_COLORS[i % LINE_COLORS.length]} />
          ))}
        </div>
      )}
    </div>
  );
}

/** One drive, scaled to its own range so small changes show. */
function DriveChart({ mount, rows, color }: { mount: string; rows: Record<string, number>[]; color: string }) {
  const id = `trend-${mount.replace(/[^a-z0-9]/gi, "")}`;
  return (
    <div>
      <div className="text-sm font-medium mb-1">{mount.replace(/\\$/, "")} free</div>
      <div className="h-44">
        <ResponsiveContainer>
          <AreaChart data={rows} margin={{ top: 6, right: 8, bottom: 0, left: 0 }}>
            <defs>
              <linearGradient id={id} x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stopColor={color} stopOpacity={0.3} />
                <stop offset="100%" stopColor={color} stopOpacity={0} />
              </linearGradient>
            </defs>
            <CartesianGrid stroke="rgb(var(--line))" vertical={false} />
            <XAxis dataKey="day" tickFormatter={label} stroke="rgb(var(--muted))" fontSize={12} tickLine={false} minTickGap={28} />
            <YAxis
              stroke="rgb(var(--muted))"
              fontSize={12}
              tickLine={false}
              axisLine={false}
              width={60}
              domain={[(min: number) => Math.max(0, Math.floor(min * 0.95)), (max: number) => Math.ceil(max * 1.03)]}
              tickFormatter={(v: number) => `${v.toFixed(0)} GB`}
            />
            <Tooltip
              labelFormatter={(d: number) => label(d)}
              formatter={(v: number) => [bytes(v * GB), "Free"]}
              contentStyle={{ background: "rgb(var(--card))", border: "1px solid rgb(var(--line))", borderRadius: 10, color: "rgb(var(--ink))" }}
            />
            <Area type="monotone" dataKey={mount} stroke={color} strokeWidth={2.5} fill={`url(#${id})`} connectNulls dot={false} />
          </AreaChart>
        </ResponsiveContainer>
      </div>
    </div>
  );
}
