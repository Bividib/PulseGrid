type RegionKind = "eu" | "gb" | "ca" | "sg" | "au" | "us" | "global";

function regionKind(region?: string | null): RegionKind {
  const value = (region ?? "").toLowerCase();
  if (value.startsWith("eu")) return "eu";
  if (value.startsWith("uk") || value.startsWith("gb")) return "gb";
  if (value.startsWith("ca")) return "ca";
  if (value.startsWith("ap") || value.includes("singapore")) return "sg";
  if (value.startsWith("au")) return "au";
  if (
    value.startsWith("am") ||
    value.startsWith("us") ||
    value.startsWith("na")
  )
    return "us";
  return "global";
}

export function regionFlag(region?: string | null) {
  const labels: Record<RegionKind, string> = {
    eu: "EU",
    gb: "UK",
    ca: "CA",
    sg: "SG",
    au: "AU",
    us: "US",
    global: "Global",
  };
  return labels[regionKind(region)];
}

function FlagMark({ region }: { region?: string | null }) {
  const kind = regionKind(region);
  if (kind === "eu") {
    return (
      <svg className="region-flag" viewBox="0 0 24 16" aria-hidden="true">
        <rect width="24" height="16" rx="2" fill="#164194" />
        {[0, 60, 120, 180, 240, 300].map((degrees) => {
          const radians = (degrees * Math.PI) / 180;
          return (
            <circle
              key={degrees}
              cx={12 + Math.cos(radians) * 4}
              cy={8 + Math.sin(radians) * 4}
              r="0.75"
              fill="#ffdf00"
            />
          );
        })}
      </svg>
    );
  }
  if (kind === "us") {
    return (
      <svg className="region-flag" viewBox="0 0 24 16" aria-hidden="true">
        <rect width="24" height="16" rx="2" fill="#fff" />
        {[0, 4, 8, 12].map((y) => (
          <rect key={y} y={y} width="24" height="2" fill="#b22234" />
        ))}
        <path d="M0 0h10v8H0z" fill="#3c3b6e" />
        <circle cx="3" cy="2.5" r=".7" fill="#fff" />
        <circle cx="7" cy="2.5" r=".7" fill="#fff" />
        <circle cx="5" cy="5.5" r=".7" fill="#fff" />
      </svg>
    );
  }
  if (kind === "gb") {
    return (
      <svg className="region-flag" viewBox="0 0 24 16" aria-hidden="true">
        <rect width="24" height="16" rx="2" fill="#21468b" />
        <path d="M0 0l24 16M24 0L0 16" stroke="#fff" strokeWidth="4" />
        <path d="M0 0l24 16M24 0L0 16" stroke="#cf142b" strokeWidth="1.5" />
        <path d="M12 0v16M0 8h24" stroke="#fff" strokeWidth="5" />
        <path d="M12 0v16M0 8h24" stroke="#cf142b" strokeWidth="2.5" />
      </svg>
    );
  }
  if (kind === "ca") {
    return (
      <svg className="region-flag" viewBox="0 0 24 16" aria-hidden="true">
        <rect width="24" height="16" rx="2" fill="#fff" />
        <path d="M0 0h5v16H0zM19 0h5v16h-5z" fill="#d80621" />
        <path
          d="M12 3l1 3 2-1-1 3 2 1-3 1 .2 3h-2.4l.2-3-3-1 2-1-1-3 2 1z"
          fill="#d80621"
        />
      </svg>
    );
  }
  if (kind === "sg") {
    return (
      <svg className="region-flag" viewBox="0 0 24 16" aria-hidden="true">
        <rect width="24" height="8" rx="2" fill="#ef3340" />
        <path d="M0 8h24v8H0z" fill="#fff" />
        <circle cx="6" cy="4" r="2.5" fill="#fff" />
        <circle cx="7" cy="4" r="2" fill="#ef3340" />
      </svg>
    );
  }
  if (kind === "au") {
    return (
      <svg className="region-flag" viewBox="0 0 24 16" aria-hidden="true">
        <rect width="24" height="16" rx="2" fill="#012169" />
        <path
          d="M4 2l.8 2 2.2.1-1.7 1.4.6 2.2L4 6.5 2.1 7.7l.6-2.2L1 4.1 3.2 4zM17 5l.5 1.3 1.5.1-1.2 1 .4 1.4L17 8l-1.2.8.4-1.4-1.2-1 1.5-.1z"
          fill="#fff"
        />
      </svg>
    );
  }
  return (
    <span className="region-globe" aria-hidden="true">
      ◎
    </span>
  );
}

export function RegionLabel({
  region,
  fallback = "Any region",
}: {
  region?: string | null;
  fallback?: string;
}) {
  return (
    <span className="region-label">
      <FlagMark region={region} />
      {region || fallback}
    </span>
  );
}
