import { useEffect, useMemo, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import {
  AlertTriangle,
  Check,
  ChevronRight,
  Clipboard,
  Copy,
  ExternalLink,
  Inbox,
  MessageSquareMore,
  RefreshCw,
  RotateCcw,
  Search,
  Trash2,
  X,
} from "lucide-react";
import { operationsApi, type BrokerMessage } from "../api/operations";
import { ApiError } from "../api/client";
import { qk } from "../lib/queryKeys";
import { formatDateTime } from "../lib/format";
import { Pagination } from "../components/data/Pagination";

type Dialog = "retry" | "delete" | null;

function bytes(value: number) {
  if (value < 1024) return `${value} B`;
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} KB`;
  return `${(value / 1024 / 1024).toFixed(1)} MB`;
}

async function writeClipboard(value: string) {
  try {
    await navigator.clipboard.writeText(value);
    return true;
  } catch {
    const field = document.createElement("textarea");
    field.value = value;
    field.setAttribute("readonly", "");
    field.style.position = "fixed";
    field.style.opacity = "0";
    document.body.appendChild(field);
    field.select();
    const copied = document.execCommand("copy");
    field.remove();
    return copied;
  }
}

function copy(value?: string | null) {
  if (value) void writeClipboard(value);
}

function errorMessage(error: unknown) {
  return error instanceof ApiError ? error.body.message : error instanceof Error ? error.message : "The request could not be completed.";
}

export function BrokerPage() {
  const queryClient = useQueryClient();
  const [queueSearch, setQueueSearch] = useState("");
  const [messageSearch, setMessageSearch] = useState("");
  const [debouncedMessageSearch, setDebouncedMessageSearch] = useState("");
  const [type, setType] = useState("");
  const [selectedQueue, setSelectedQueue] = useState("");
  const [selectedMessageId, setSelectedMessageId] = useState("");
  const [inspectorOpen, setInspectorOpen] = useState(true);
  const [page, setPage] = useState(0);
  const [tab, setTab] = useState<"overview" | "payload">("overview");
  const [dialog, setDialog] = useState<Dialog>(null);
  const [destination, setDestination] = useState("");
  const [deleteConfirmed, setDeleteConfirmed] = useState(false);
  const [feedback, setFeedback] = useState<{ kind: "success" | "warning"; text: string } | null>(null);

  useEffect(() => {
    const timeout = window.setTimeout(() => setDebouncedMessageSearch(messageSearch.trim()), 450);
    return () => window.clearTimeout(timeout);
  }, [messageSearch]);

  const queues = useQuery({
    queryKey: qk.brokerQueues(queueSearch),
    queryFn: () => operationsApi.brokerQueues(queueSearch),
    refetchInterval: 30_000,
  });

  useEffect(() => {
    if (!queues.data?.items.length) return;
    if (queues.data.items.some((queue) => queue.name === selectedQueue)) return;
    const initial = queues.data.items.find((queue) => queue.deliveryIncident) ?? queues.data.items[0];
    setSelectedQueue(initial.name);
  }, [queues.data, selectedQueue]);

  useEffect(() => {
    setPage(0);
    setSelectedMessageId("");
    setInspectorOpen(true);
    setFeedback(null);
  }, [selectedQueue, debouncedMessageSearch, type]);

  const messages = useQuery({
    queryKey: qk.brokerMessages(selectedQueue, debouncedMessageSearch, type, page),
    queryFn: () => operationsApi.brokerMessages(selectedQueue, debouncedMessageSearch, type, page),
    enabled: Boolean(selectedQueue),
    refetchInterval: 15_000,
  });

  useEffect(() => {
    if (!messages.data || !inspectorOpen) return;
    if (messages.data.items.some((message) => message.messageId === selectedMessageId)) return;
    setSelectedMessageId(messages.data.items[0]?.messageId ?? "");
  }, [inspectorOpen, messages.data, selectedMessageId]);

  const detail = useQuery({
    queryKey: qk.brokerMessage(selectedQueue, selectedMessageId),
    queryFn: () => operationsApi.brokerMessage(selectedQueue, selectedMessageId),
    enabled: Boolean(selectedQueue && selectedMessageId),
  });
  const selectedQueueData = queues.data?.items.find((queue) => queue.name === selectedQueue);
  const selected = inspectorOpen ? detail.data : undefined;
  const messageTypes = useMemo(() => [...new Set(messages.data?.items.map((message) => message.messageType) ?? [])].sort(), [messages.data]);
  const destinationOptions = queues.data?.items.filter((queue) => !queue.deliveryIncident && queue.state === "ACTIVE"
    && queue.name === selected?.suggestedDestination) ?? [];

  const refresh = async () => {
    await queryClient.invalidateQueries({ queryKey: ["broker"] });
  };

  const retry = useMutation({
    mutationFn: () => operationsApi.retryBrokerMessage(selectedQueue, selectedMessageId, destination),
    onSuccess: async (result) => {
      setDialog(null);
      setFeedback({ kind: result.manualCleanupRequired ? "warning" : "success", text: result.message });
      await refresh();
    },
  });
  const remove = useMutation({
    mutationFn: () => operationsApi.deleteBrokerMessage(selectedQueue, selectedMessageId),
    onSuccess: async (result) => {
      setDialog(null);
      setDeleteConfirmed(false);
      setSelectedMessageId("");
      setInspectorOpen(false);
      setFeedback({ kind: "success", text: result.message });
      await refresh();
    },
  });

  function openRetry() {
    setDestination(selected?.suggestedDestination && destinationOptions.some((queue) => queue.name === selected.suggestedDestination)
      ? selected.suggestedDestination : "");
    setDialog("retry");
  }

  return (
    <main className="broker-page">
      <header className="broker-page-heading">
        <div><h1>Message Broker</h1><p>Browse PulseGrid queues, inspect messages safely, and review delivery incidents.</p></div>
        <button className="broker-refresh" onClick={() => void refresh()} disabled={queues.isFetching || messages.isFetching}><RefreshCw size={16} /> Refresh</button>
      </header>

      {feedback && <div className={`broker-feedback ${feedback.kind}`} role="status">
        {feedback.kind === "warning" ? <AlertTriangle size={18} /> : <Check size={18} />}
        <span><b>{feedback.kind === "warning" ? "Retry delivery partially completed" : "Operation completed"}</b>{feedback.text}</span>
        <button aria-label="Dismiss message" onClick={() => setFeedback(null)}><X size={16} /></button>
      </div>}

      <section className="broker-workspace">
        <aside className="broker-queues" aria-label="Broker queues">
          <div className="broker-pane-title"><div><Inbox size={18} /><h2>Queues</h2></div><small>{queues.data?.items.length ?? 0} queues</small></div>
          <label className="broker-search"><Search size={16} /><span className="sr-only">Search queues</span><input value={queueSearch} onChange={(event) => setQueueSearch(event.target.value)} placeholder="Search queues…" /></label>
          {queues.isError && <p className="broker-inline-error">{errorMessage(queues.error)}</p>}
          <div className="broker-queue-list">
            {queues.data?.items.map((queue) => <button key={queue.name} className={`${selectedQueue === queue.name ? "selected" : ""} ${queue.deliveryIncident ? "incident" : ""}`} onClick={() => setSelectedQueue(queue.name)}>
              <span className="broker-queue-icon">{queue.deliveryIncident ? <AlertTriangle size={17} /> : <MessageSquareMore size={17} />}</span>
              <span className="broker-queue-copy"><b>{queue.name}</b><small>{queue.deliveryIncident ? "Manual review" : queue.type}</small></span>
              <span className="broker-queue-meta"><b>{queue.depth}</b><small>{queue.consumers} consumer{queue.consumers === 1 ? "" : "s"}</small></span>
            </button>)}
          </div>
        </aside>

        <section className="broker-messages" aria-label="Queue messages">
          <div className="broker-pane-title">
            <div><h2>{selectedQueue || "Select a queue"}</h2>{selectedQueueData?.deliveryIncident && <span className="incident-label">Delivery incidents</span>}</div>
            <small>{selectedQueueData?.deliveryIncident ? "Quarantined messages awaiting review" : "Safe browse — messages are not consumed"}</small>
          </div>
          <div className="broker-message-filters">
            <label className="broker-search"><Search size={16} /><span className="sr-only">Search messages</span><input value={messageSearch} onChange={(event) => setMessageSearch(event.target.value)} placeholder="Search messages…" /></label>
            <select aria-label="Message type" value={type} onChange={(event) => setType(event.target.value)}><option value="">All message types</option>{messageTypes.map((value) => <option key={value}>{value}</option>)}</select>
          </div>
          {messages.isError ? <div className="broker-empty"><AlertTriangle /><h3>Messages unavailable</h3><p>{errorMessage(messages.error)}</p></div>
            : messages.isLoading ? <div className="broker-empty"><RefreshCw className="spin" /><p>Browsing messages…</p></div>
            : !messages.data?.items.length ? <div className="broker-empty"><Inbox /><h3>No messages found</h3><p>This queue currently has no messages matching the filters.</p></div>
            : <>
              <div className="broker-table-wrap"><table className="broker-message-table"><thead><tr><th>Received</th><th>Message type</th><th>{selectedQueueData?.deliveryIncident ? "Original destination" : "Related job"}</th><th>Payload</th></tr></thead>
                <tbody>{messages.data.items.map((message) => <tr key={message.messageId} className={selectedMessageId === message.messageId && inspectorOpen ? "selected" : ""} onClick={() => { setInspectorOpen(true); setSelectedMessageId(message.messageId); }}>
                  <td><button className="broker-row-select" aria-label={`Inspect ${message.messageType}`}><span className={message.state === "QUARANTINED" ? "incident-dot" : "queue-dot"} />{formatDateTime(message.receivedAt)}</button></td>
                  <td><b>{message.messageType}</b><small>{message.state === "QUARANTINED" ? "Quarantined" : "Queued"}</small></td>
                  <td>{message.destination}</td><td>{bytes(message.payloadSize)}</td>
                </tr>)}</tbody></table></div>
              <footer className="broker-table-footer"><span>{messages.data.totalItems} message{messages.data.totalItems === 1 ? "" : "s"}{messages.data.truncated ? "+" : ""}</span><Pagination page={page} totalPages={messages.data.totalPages} onChange={setPage} /></footer>
            </>}
        </section>

        <aside className="broker-inspector" aria-label="Selected message">
          <div className="broker-pane-title"><div><MessageSquareMore size={18} /><h2>Selected message</h2></div>{selected && <button aria-label="Clear selected message" onClick={() => { setInspectorOpen(false); setSelectedMessageId(""); }}><X size={17} /></button>}</div>
          {!selected ? <div className="broker-empty"><MessageSquareMore /><h3>Select a message</h3><p>Choose a message to inspect its identifiers, routing details, and payload.</p></div> : <>
            {selected.state === "QUARANTINED" && <div className={`incident-banner ${selected.retryAllowed ? "" : "blocked"}`}><AlertTriangle size={19} /><span><b>{selected.retryAllowed ? "Eligible for controlled retry" : "Retry blocked"}</b>{selected.retryReason}</span></div>}
            <div className="broker-inspector-tabs" role="tablist"><button role="tab" aria-selected={tab === "overview"} onClick={() => setTab("overview")}>Overview</button><button role="tab" aria-selected={tab === "payload"} onClick={() => setTab("payload")}>Payload</button></div>
            {tab === "overview" ? <MessageOverview message={selected} /> : <MessagePayload message={selected} />}
            <div className="broker-actions">
              {selected.state === "QUARANTINED" && selected.retryAllowed && <button className="primary" onClick={openRetry}><RotateCcw size={16} /> Retry delivery</button>}
              {selected.jobId && <Link to={`/jobs/${selected.jobId}`}><ExternalLink size={16} /> Open related job</Link>}
              {queues.data?.brokerManagerUrl && <a href={queues.data.brokerManagerUrl} target="_blank" rel="noreferrer"><ExternalLink size={16} /> Open Broker Manager</a>}
              <button className="danger-outline" onClick={() => setDialog("delete")}><Trash2 size={16} /> Delete permanently</button>
            </div>
          </>}
        </aside>
      </section>

      {dialog === "retry" && selected && <RetryDialog message={selected} destination={destination} destinations={destinationOptions.map((queue) => queue.name)} busy={retry.isPending} error={retry.error ? errorMessage(retry.error) : ""} onDestination={setDestination} onCancel={() => setDialog(null)} onConfirm={() => retry.mutate()} />}
      {dialog === "delete" && selected && <DeleteDialog message={selected} confirmed={deleteConfirmed} busy={remove.isPending} error={remove.error ? errorMessage(remove.error) : ""} onConfirmed={setDeleteConfirmed} onCancel={() => { setDialog(null); setDeleteConfirmed(false); }} onConfirm={() => remove.mutate()} />}
    </main>
  );
}

function MessageOverview({ message }: { message: BrokerMessage }) {
  const values = [
    ["Current queue", message.currentQueue], ["Original destination", message.originalDestination],
    ["Message type", message.messageType], ["Queued / published", formatDateTime(message.receivedAt)],
    ["Message ID", message.messageId], ["Correlation ID", message.correlationId], ["Related job", message.jobId],
    ["Attempt ID", message.attemptId], ["Worker", message.worker], ["Region", message.region],
    ["Delivery count", String(message.deliveryCount)], ["Payload size", bytes(message.payloadSize)],
  ].filter((entry): entry is [string, string] => Boolean(entry[1]));
  return <dl className="broker-detail-list">{values.map(([label, value]) => <div className={["Current queue", "Message type"].includes(label) ? "compact-value" : ""} key={label}><dt>{label}</dt><dd><span>{value}</span>{["Message ID", "Correlation ID", "Related job", "Attempt ID"].includes(label) && <button aria-label={`Copy ${label}`} onClick={() => copy(value)}><Clipboard size={14} /></button>}</dd></div>)}</dl>;
}

function MessagePayload({ message }: { message: BrokerMessage }) {
  const [copied, setCopied] = useState(false);
  useEffect(() => {
    if (!copied) return;
    const timeout = window.setTimeout(() => setCopied(false), 1_800);
    return () => window.clearTimeout(timeout);
  }, [copied]);
  let value = message.payload;
  if (message.jsonPayload) try { value = JSON.stringify(JSON.parse(value), null, 2); } catch { /* use original */ }
  const handleCopy = async () => {
    setCopied(await writeClipboard(message.payload));
  };
  return <section className="broker-payload"><header><span>{message.jsonPayload ? "JSON payload" : "Message payload"}</span><button className={copied ? "copied" : ""} aria-live="polite" onClick={() => void handleCopy()}>{copied ? <Check size={15} /> : <Copy size={15} />} {copied ? "Copied" : "Copy"}</button></header><pre>{value || "This message has an empty payload."}</pre></section>;
}

function RetryDialog({ message, destination, destinations, busy, error, onDestination, onCancel, onConfirm }: { message: BrokerMessage; destination: string; destinations: string[]; busy: boolean; error: string; onDestination: (value: string) => void; onCancel: () => void; onConfirm: () => void }) {
  return <div className="broker-dialog-layer" onMouseDown={(event) => event.target === event.currentTarget && onCancel()}><section className="broker-dialog" role="dialog" aria-modal="true" aria-labelledby="retry-title">
    <header><span className="broker-dialog-icon"><RotateCcw /></span><div><h2 id="retry-title">Retry delivery</h2><p>Republish this quarantined message to a compatible PulseGrid queue.</p></div><button aria-label="Close" onClick={onCancel}><X /></button></header>
    <ol className="broker-retry-steps"><li>Publish a copy to the selected destination.</li><li>Wait for broker acknowledgement.</li><li>Remove the quarantined original after publication succeeds.</li><li>Record the operation in the audit history.</li></ol>
    <dl className="broker-dialog-summary"><div><dt>Source queue</dt><dd>{message.currentQueue}</dd></div><div><dt>Message ID</dt><dd>{message.messageId}</dd></div></dl>
    <label>Destination queue<select value={destination} onChange={(event) => onDestination(event.target.value)}>{destinations.map((value) => <option key={value}>{value}</option>)}</select></label>
    <div className="broker-compatibility"><Check size={16} /><span><b>Compatible destination</b>Only active PulseGrid queues can be selected.</span></div>
    <div className="broker-dialog-warning"><AlertTriangle size={17} /><span><b>Retrying does not correct the original problem.</b>The message may return to the delivery-incident queue.</span></div>
    {error && <p className="broker-dialog-error" role="alert">{error}</p>}
    <footer><button onClick={onCancel}>Cancel</button><button className="primary" disabled={busy || !destination} onClick={onConfirm}><RotateCcw size={16} /> {busy ? "Retrying…" : "Retry delivery"}</button></footer>
  </section></div>;
}

function DeleteDialog({ message, confirmed, busy, error, onConfirmed, onCancel, onConfirm }: { message: BrokerMessage; confirmed: boolean; busy: boolean; error: string; onConfirmed: (value: boolean) => void; onCancel: () => void; onConfirm: () => void }) {
  return <div className="broker-dialog-layer" onMouseDown={(event) => event.target === event.currentTarget && onCancel()}><section className="broker-dialog delete" role="alertdialog" aria-modal="true" aria-labelledby="delete-message-title">
    <header><span className="broker-dialog-icon danger"><AlertTriangle /></span><div><h2 id="delete-message-title">Delete message permanently</h2><p>The broker message cannot be recovered. PostgreSQL job history and audit records will remain.</p></div><button aria-label="Close" onClick={onCancel}><X /></button></header>
    <dl className="broker-dialog-summary"><div><dt>Current queue</dt><dd>{message.currentQueue}</dd></div><div><dt>Message ID</dt><dd>{message.messageId}</dd></div>{message.jobId && <div><dt>Related job</dt><dd>{message.jobId}</dd></div>}</dl>
    <label className="broker-delete-check"><input type="checkbox" checked={confirmed} onChange={(event) => onConfirmed(event.target.checked)} /> I understand this permanently removes the broker message.</label>
    {error && <p className="broker-dialog-error" role="alert">{error}</p>}
    <footer><button onClick={onCancel}>Cancel</button><button className="danger" disabled={!confirmed || busy} onClick={onConfirm}><Trash2 size={16} /> {busy ? "Deleting…" : "Delete permanently"}</button></footer>
  </section></div>;
}
