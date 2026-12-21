import type { RunListResponse, RunSummaryView } from "../../../types/execution.ts";

const terminalStatuses = new Set(["SUCCEEDED", "FAILED", "CANCELLED", "INTERRUPTED"]);

export function isTerminalRunStatus(status: string | undefined): boolean {
  return !!status && terminalStatuses.has(status);
}

export function sessionRun(runs: RunSummaryView[], activeRunId: string | null) {
  if (activeRunId) return runs.find((run) => run.runId === activeRunId);
  return runs.find((run) => !run.interrupted && (run.status === "QUEUED" || run.status === "RUNNING"));
}

export function createSessionRunReader(load: () => Promise<RunListResponse>) {
  let pending: Promise<RunListResponse> | undefined;
  return {
    invalidate() {
      pending = undefined;
    },
    async read(fresh = false) {
      if (pending && !fresh) return;
      const request = load();
      pending = request;
      try {
        const { runs } = await request;
        if (pending === request) return { runs };
      } catch (error) {
        if (pending === request) {
          return { error: error instanceof Error && error.message ? error.message : "暂时无法读取执行记录" };
        }
      } finally {
        if (pending === request) pending = undefined;
      }
    },
  };
}
