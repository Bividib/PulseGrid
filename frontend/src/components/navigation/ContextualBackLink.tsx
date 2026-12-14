import type { ReactNode } from "react";
import { Link, useLocation, type Location } from "react-router-dom";
import { ArrowLeft } from "lucide-react";

type NavigationTrail = {
  to: string;
  label: string;
  parent?: NavigationTrail;
};

type NavigationState = {
  navigationTrail?: NavigationTrail;
};

function trailFrom(state: unknown): NavigationTrail | undefined {
  if (!state || typeof state !== "object") return undefined;
  const trail = (state as NavigationState).navigationTrail;
  return trail && typeof trail.to === "string" && typeof trail.label === "string"
    ? trail
    : undefined;
}

export function navigationState(location: Location, label: string): NavigationState {
  return {
    navigationTrail: {
      to: `${location.pathname}${location.search}${location.hash}`,
      label,
      parent: trailFrom(location.state),
    },
  };
}

export function ContextualBackLink({
  fallbackTo,
  fallbackLabel,
  className = "back-link",
  icon = <ArrowLeft size={16} />,
  contextualOnly = false,
}: {
  fallbackTo: string;
  fallbackLabel: string;
  className?: string;
  icon?: ReactNode;
  contextualOnly?: boolean;
}) {
  const location = useLocation();
  const trail = trailFrom(location.state);
  if (contextualOnly && !trail) return null;
  return (
    <Link
      className={className}
      to={trail?.to ?? fallbackTo}
      state={trail?.parent ? { navigationTrail: trail.parent } : undefined}
    >
      {icon}
      Back to {trail?.label ?? fallbackLabel}
    </Link>
  );
}
