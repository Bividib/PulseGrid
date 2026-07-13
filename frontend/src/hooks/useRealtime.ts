import { useEffect, useState } from "react";
import { useQueryClient } from "@tanstack/react-query";
import type { User } from "../api/contracts";

export function useRealtime(user: User | null) {
  const qc = useQueryClient();
  const [state, setState] = useState<"idle" | "connected" | "disconnected">("idle");
  useEffect(() => {
    if (!user) { setState("idle"); return; }
    let socket: WebSocket | undefined, timer: number | undefined, closed = false, attempt = 0;
    const seenEventIds = new Set<string>();
    const eventOrder: string[] = [];
    const connect = () => {
      socket = new WebSocket(`${location.protocol === "https:" ? "wss" : "ws"}://${location.host}/ws`);
      socket.onopen = () => { attempt = 0; setState("connected"); qc.invalidateQueries(); };
      socket.onmessage = (message) => { try { const event = JSON.parse(message.data) as { eventId?: string; jobId?: string }; if (event.eventId && seenEventIds.has(event.eventId)) return; if (event.eventId) { seenEventIds.add(event.eventId); eventOrder.push(event.eventId); if (eventOrder.length > 500) { const oldest = eventOrder.shift(); if (oldest) seenEventIds.delete(oldest); } } qc.invalidateQueries({ queryKey: ["jobs"] }); qc.invalidateQueries({ queryKey: ["activity"] }); if (event.jobId) { qc.invalidateQueries({ queryKey: ["job", event.jobId] }); qc.invalidateQueries({ queryKey: ["attempts", event.jobId] }); qc.invalidateQueries({ queryKey: ["events", event.jobId] }); } } catch { /* malformed advisory message is ignored */ } };
      socket.onclose = () => { if (closed) return; setState("disconnected"); timer = window.setTimeout(connect, Math.min(30_000, 1000 * 2 ** attempt++) + Math.random() * 500); };
    };
    connect();
    return () => { closed = true; if (timer) clearTimeout(timer); socket?.close(); };
  }, [user, qc]);
  return state;
}
