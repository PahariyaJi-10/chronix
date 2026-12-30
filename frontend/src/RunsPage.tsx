
import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  Activity,
  AlertCircle,
  ArrowLeft,
  CheckCircle2,
  Clock3,
  Eye,
  GitBranch,
  RefreshCw,
  Search,
  X,
  XCircle,
} from 'lucide-react'

type RunStatus =
  | 'PENDING'
  | 'RUNNING'
  | 'COMPLETED'
  | 'FAILED'
  | 'CANCELLED'

type ExecutionStatus =
  | 'PENDING'
  | 'RUNNING'
  | 'COMPLETED'
  | 'FAILED'
  | 'CANCELLED'

interface Execution {
  id: number
  jobId: number
  status: ExecutionStatus
  startedAt: string | null
  finishedAt: string | null
  attemptNumber: number
  errorMessage: string | null
}

interface JobRun {
  id: number
  jobId: number
  jobName: string
  status: RunStatus
  triggerType: string
  occurrenceKey: string
  scheduledFor: string | null
  createdAt: string | null
  updatedAt: string | null
  startedAt: string | null
  finishedAt: string | null
  attemptCount: number
  errorMessage: string | null
  executions: Execution[]
}

const PAGE_SIZE = 10

function formatDate(value: string | null) {
  if (!value) return '—'

  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '—'

  return date.toLocaleString('en-IN', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  })
}

function duration(start: string | null, end: string | null) {
  if (!start) return '—'

  const startMs = new Date(start).getTime()
  const endMs = end ? new Date(end).getTime() : Date.now()

  if (!Number.isFinite(startMs) || !Number.isFinite(endMs)) return '—'

  const ms = Math.max(0, endMs - startMs)

  if (ms < 1000) return `${Math.round(ms)} ms`
  if (ms < 60000) return `${(ms / 1000).toFixed(2)} s`

  const minutes = Math.floor(ms / 60000)
  const seconds = Math.floor((ms % 60000) / 1000)
  return `${minutes}m ${seconds}s`
}

function StatusBadge({ status }: { status: string }) {
  return (
    <span className={`status-badge status-${status.toLowerCase()}`}>
      <span className="status-dot" />
      {status.toLowerCase()}
    </span>
  )
}

export default function RunsPage() {
  const [runs, setRuns] = useState<JobRun[]>([])
  const [selectedRun, setSelectedRun] = useState<JobRun | null>(null)
  const [loading, setLoading] = useState(true)
  const [detailLoading, setDetailLoading] = useState(false)
  const [refreshing, setRefreshing] = useState(false)
  const [error, setError] = useState('')
  const [detailError, setDetailError] = useState('')
  const [search, setSearch] = useState('')
  const [statusFilter, setStatusFilter] = useState('ALL')
  const [triggerFilter, setTriggerFilter] = useState('ALL')
  const [page, setPage] = useState(0)

  const loadRuns = useCallback(async (refresh = false) => {
    if (refresh) setRefreshing(true)
    else setLoading(true)

    try {
      const response = await fetch('/api/runs')

      if (!response.ok) {
        throw new Error(`Runs API returned HTTP ${response.status}`)
      }

      const data = await response.json()
      setRuns(Array.isArray(data) ? data : [])
      setError('')
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to load runs.')
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  const loadRunDetails = useCallback(async (runId: number) => {
    setDetailLoading(true)
    setDetailError('')

    try {
      const response = await fetch(`/api/runs/${runId}`)

      if (!response.ok) {
        throw new Error(`Run details API returned HTTP ${response.status}`)
      }

      const data: JobRun = await response.json()
      setSelectedRun(data)
    } catch (err) {
      setDetailError(
        err instanceof Error ? err.message : 'Unable to load run details.',
      )
    } finally {
      setDetailLoading(false)
    }
  }, [])

  useEffect(() => {
    void loadRuns()

    const interval = window.setInterval(() => {
      void loadRuns(true)
    }, 5000)

    return () => window.clearInterval(interval)
  }, [loadRuns])

  const filtered = useMemo(() => {
    const query = search.trim().toLowerCase()

    return runs.filter((run) => {
      const matchesSearch =
        !query ||
        String(run.id).includes(query) ||
        String(run.jobId).includes(query) ||
        run.jobName.toLowerCase().includes(query) ||
        run.occurrenceKey.toLowerCase().includes(query)

      const matchesStatus =
        statusFilter === 'ALL' || run.status === statusFilter

      const matchesTrigger =
        triggerFilter === 'ALL' || run.triggerType === triggerFilter

      return matchesSearch && matchesStatus && matchesTrigger
    })
  }, [runs, search, statusFilter, triggerFilter])

  const counts = useMemo(() => ({
    total: runs.length,
    completed: runs.filter((run) => run.status === 'COMPLETED').length,
    failed: runs.filter((run) => run.status === 'FAILED').length,
    running: runs.filter((run) => run.status === 'RUNNING').length,
    pending: runs.filter((run) => run.status === 'PENDING').length,
  }), [runs])

  const totalPages = Math.max(1, Math.ceil(filtered.length / PAGE_SIZE))
  const currentPage = Math.min(page, totalPages - 1)
  const visible = filtered.slice(
    currentPage * PAGE_SIZE,
    (currentPage + 1) * PAGE_SIZE,
  )

  function updateSearch(value: string) {
    setSearch(value)
    setPage(0)
  }

  function updateStatus(value: string) {
    setStatusFilter(value)
    setPage(0)
  }

  function updateTrigger(value: string) {
    setTriggerFilter(value)
    setPage(0)
  }

  function openRun(run: JobRun) {
    setSelectedRun(run)
    setDetailError('')
    void loadRunDetails(run.id)
  }

  function closeDetails() {
    setSelectedRun(null)
    setDetailError('')
  }

  const detailExecutions = selectedRun?.executions ?? []

  return (
    <div className="dashboard-content runs-page">
      {selectedRun ? (
        <>
          <section className="page-heading">
            <div>
              <button className="runs-back-button" onClick={closeDetails}>
                <ArrowLeft size={15} />
                Back to runs
              </button>

              <div className="eyebrow">
                <GitBranch size={13} />
                RUN EXECUTION TIMELINE
              </div>

              <h1>Run #{selectedRun.id}</h1>
              <p>
                {selectedRun.jobName} · Job #{selectedRun.jobId}
              </p>
            </div>

            <button
              className="refresh-button"
              onClick={() => void loadRunDetails(selectedRun.id)}
              disabled={detailLoading}
            >
              <RefreshCw
                size={15}
                className={detailLoading ? 'spinning' : ''}
              />
              Refresh details
            </button>
          </section>

          {detailError && (
            <div className="execution-error">
              <AlertCircle size={17} />
              <span>{detailError}</span>
              <button onClick={() => void loadRunDetails(selectedRun.id)}>
                Retry
              </button>
            </div>
          )}

          <section className="runs-detail-status">
            <div>
              <span>Run status</span>
              <StatusBadge status={selectedRun.status} />
            </div>
            <div>
              <span>Trigger</span>
              <strong>{selectedRun.triggerType}</strong>
            </div>
            <div>
              <span>Total attempts</span>
              <strong>{selectedRun.attemptCount}</strong>
            </div>
            <div>
              <span>Total duration</span>
              <strong>
                {duration(selectedRun.startedAt, selectedRun.finishedAt)}
              </strong>
            </div>
          </section>

          <section className="runs-detail-grid">
            <article className="panel runs-info-panel">
              <div className="panel-heading">
                <div>
                  <h2>Run information</h2>
                  <p>Schedule and lifecycle information</p>
                </div>
                <Clock3 size={18} />
              </div>

              <div className="runs-info-list">
                <div>
                  <span>Run ID</span>
                  <strong>#{selectedRun.id}</strong>
                </div>
                <div>
                  <span>Job</span>
                  <strong>{selectedRun.jobName} (#{selectedRun.jobId})</strong>
                </div>
                <div>
                  <span>Occurrence key</span>
                  <strong>{selectedRun.occurrenceKey}</strong>
                </div>
                <div>
                  <span>Scheduled for</span>
                  <strong>{formatDate(selectedRun.scheduledFor)}</strong>
                </div>
                <div>
                  <span>Created at</span>
                  <strong>{formatDate(selectedRun.createdAt)}</strong>
                </div>
                <div>
                  <span>Started at</span>
                  <strong>{formatDate(selectedRun.startedAt)}</strong>
                </div>
                <div>
                  <span>Finished at</span>
                  <strong>{formatDate(selectedRun.finishedAt)}</strong>
                </div>
                <div>
                  <span>Last updated</span>
                  <strong>{formatDate(selectedRun.updatedAt)}</strong>
                </div>
              </div>
            </article>

            <article className="panel runs-info-panel">
              <div className="panel-heading">
                <div>
                  <h2>Run outcome</h2>
                  <p>Final result after retry processing</p>
                </div>
                {selectedRun.status === 'COMPLETED' ? (
                  <CheckCircle2 color="#4ade80" size={19} />
                ) : selectedRun.status === 'FAILED' ? (
                  <XCircle color="#f87171" size={19} />
                ) : (
                  <Activity color="#38bdf8" size={19} />
                )}
              </div>

              <div className="runs-outcome-content">
                <StatusBadge status={selectedRun.status} />
                <strong>
                  {selectedRun.status === 'COMPLETED'
                    ? 'Run completed successfully'
                    : selectedRun.status === 'FAILED'
                      ? 'Run failed after its attempts'
                      : selectedRun.status === 'RUNNING'
                        ? 'Run is currently executing'
                        : selectedRun.status === 'PENDING'
                          ? 'Run is waiting for execution'
                          : 'Run was cancelled'}
                </strong>

                <p>
                  {selectedRun.status === 'COMPLETED'
                    ? 'The overall run succeeded. Earlier attempts may still have failed before a successful retry.'
                    : selectedRun.errorMessage ||
                      'No final error message was recorded.'}
                </p>
              </div>
            </article>
          </section>

          <section className="panel runs-timeline-panel">
            <div className="panel-heading">
              <div>
                <h2>Execution attempts</h2>
                <p>
                  {detailExecutions.length} recorded attempt
                  {detailExecutions.length === 1 ? '' : 's'}, shown chronologically
                </p>
              </div>
              <span className="record-count">
                {selectedRun.attemptCount} total attempts
              </span>
            </div>

            {detailLoading ? (
              <div className="runs-empty">Loading execution timeline...</div>
            ) : detailExecutions.length === 0 ? (
              <div className="runs-empty">
                No execution attempts have been recorded for this run yet.
              </div>
            ) : (
              <div className="runs-timeline">
                {[...detailExecutions]
                  .sort((a, b) => a.attemptNumber - b.attemptNumber)
                  .map((execution, index) => (
                    <article className="runs-timeline-item" key={execution.id}>
                      <div className="runs-timeline-marker">
                        {execution.status === 'COMPLETED' ? (
                          <CheckCircle2 size={18} />
                        ) : execution.status === 'FAILED' ? (
                          <XCircle size={18} />
                        ) : (
                          <Clock3 size={18} />
                        )}
                      </div>

                      <div className="runs-attempt-card">
                        <div className="runs-attempt-heading">
                          <div>
                            <span className="runs-attempt-number">
                              ATTEMPT {execution.attemptNumber}
                            </span>
                            <h3>Execution #{execution.id}</h3>
                          </div>
                          <StatusBadge status={execution.status} />
                        </div>

                        <div className="runs-attempt-meta">
                          <div>
                            <span>Started</span>
                            <strong>{formatDate(execution.startedAt)}</strong>
                          </div>
                          <div>
                            <span>Finished</span>
                            <strong>{formatDate(execution.finishedAt)}</strong>
                          </div>
                          <div>
                            <span>Duration</span>
                            <strong>
                              {duration(execution.startedAt, execution.finishedAt)}
                            </strong>
                          </div>
                        </div>

                        {execution.errorMessage && (
                          <div className="runs-attempt-error">
                            <AlertCircle size={15} />
                            <div>
                              <strong>Attempt error</strong>
                              <p>{execution.errorMessage}</p>
                            </div>
                          </div>
                        )}

                        {!execution.errorMessage &&
                          execution.status === 'COMPLETED' && (
                            <div className="runs-attempt-success">
                              <CheckCircle2 size={15} />
                              Attempt completed successfully.
                            </div>
                          )}
                      </div>

                      {index < detailExecutions.length - 1 && (
                        <div className="runs-timeline-line" />
                      )}
                    </article>
                  ))}
              </div>
            )}
          </section>
        </>
      ) : (
        <>
          <section className="page-heading">
            <div>
              <div className="eyebrow">
                <GitBranch size={13} />
                JOB RUN MONITORING
              </div>
              <h1>Job Runs</h1>
              <p>
                Track scheduled runs, retries, final outcomes, and execution
                timelines.
              </p>
            </div>

            <button
              className="refresh-button"
              onClick={() => void loadRuns(true)}
              disabled={refreshing}
            >
              <RefreshCw
                size={15}
                className={refreshing ? 'spinning' : ''}
              />
              Refresh
            </button>
          </section>

          {error && (
            <div className="execution-error">
              <AlertCircle size={17} />
              <span>{error}</span>
              <button onClick={() => void loadRuns(true)}>Retry</button>
            </div>
          )}

          <section className="execution-stat-grid">
            <div className="execution-stat-card">
              <div className="execution-stat-icon blue">
                <GitBranch size={19} />
              </div>
              <span>Total runs</span>
              <strong>{counts.total.toLocaleString('en-IN')}</strong>
              <small>Recorded job runs</small>
            </div>

            <div className="execution-stat-card">
              <div className="execution-stat-icon green">
                <CheckCircle2 size={19} />
              </div>
              <span>Completed</span>
              <strong>{counts.completed.toLocaleString('en-IN')}</strong>
              <small>Successful runs</small>
            </div>

            <div className="execution-stat-card">
              <div className="execution-stat-icon red">
                <XCircle size={19} />
              </div>
              <span>Failed</span>
              <strong>{counts.failed.toLocaleString('en-IN')}</strong>
              <small>Permanently failed runs</small>
            </div>

            <div className="execution-stat-card">
              <div className="execution-stat-icon cyan">
                <Activity size={19} />
              </div>
              <span>Active runs</span>
              <strong>
                {(counts.running + counts.pending).toLocaleString('en-IN')}
              </strong>
              <small>
                {counts.running} running · {counts.pending} pending
              </small>
            </div>
          </section>

          <section className="execution-history-panel">
            <div className="execution-panel-heading">
              <div>
                <h2>Run records</h2>
                <p>{filtered.length} matching job runs</p>
              </div>
              <span className="execution-live-indicator">
                <span /> Auto-refresh: 5s
              </span>
            </div>

            <div className="execution-toolbar runs-toolbar">
              <div className="execution-search">
                <Search size={16} />
                <input
                  value={search}
                  onChange={(event) => updateSearch(event.target.value)}
                  placeholder="Search run ID, job name, or job ID..."
                />
                {search && (
                  <button
                    onClick={() => updateSearch('')}
                    aria-label="Clear search"
                  >
                    <X size={15} />
                  </button>
                )}
              </div>

              <select
                value={statusFilter}
                onChange={(event) => updateStatus(event.target.value)}
                aria-label="Filter by run status"
              >
                <option value="ALL">All statuses</option>
                <option value="COMPLETED">Completed</option>
                <option value="FAILED">Failed</option>
                <option value="RUNNING">Running</option>
                <option value="PENDING">Pending</option>
                <option value="CANCELLED">Cancelled</option>
              </select>

              <select
                value={triggerFilter}
                onChange={(event) => updateTrigger(event.target.value)}
                aria-label="Filter by trigger type"
              >
                <option value="ALL">All triggers</option>
                <option value="SCHEDULED">Scheduled</option>
                <option value="MANUAL">Manual</option>
                <option value="RETRY">Retry</option>
                <option value="DEAD_LETTER_REPROCESS">
                  Dead letter reprocess
                </option>
              </select>
            </div>

            <div className="table-container">
              <table className="jobs-table execution-table runs-table">
                <thead>
                  <tr>
                    <th>RUN</th>
                    <th>JOB</th>
                    <th>STATUS</th>
                    <th>TRIGGER</th>
                    <th>ATTEMPTS</th>
                    <th>SCHEDULED FOR</th>
                    <th>CREATED AT</th>
                    <th>DETAILS</th>
                  </tr>
                </thead>

                <tbody>
                  {loading ? (
                    <tr>
                      <td colSpan={8} className="execution-empty">
                        Loading job runs...
                      </td>
                    </tr>
                  ) : visible.length === 0 ? (
                    <tr>
                      <td colSpan={8} className="execution-empty">
                        No job runs found.
                      </td>
                    </tr>
                  ) : (
                    visible.map((run) => (
                      <tr key={run.id}>
                        <td className="execution-id">#{run.id}</td>
                        <td>
                          <div className="runs-job-cell">
                            <strong>{run.jobName}</strong>
                            <span>Job #{run.jobId}</span>
                          </div>
                        </td>
                        <td><StatusBadge status={run.status} /></td>
                        <td>
                          <span className="runs-trigger">
                            {run.triggerType.replace(/_/g, ' ')}
                          </span>
                        </td>
                        <td>#{run.attemptCount}</td>
                        <td>{formatDate(run.scheduledFor)}</td>
                        <td>{formatDate(run.createdAt)}</td>
                        <td>
                          <button
                            className="execution-view-button"
                            onClick={() => openRun(run)}
                            aria-label={`View run ${run.id}`}
                          >
                            <Eye size={15} />
                            Timeline
                          </button>
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>

            <div className="execution-pagination">
              <span>
                Showing {filtered.length === 0 ? 0 : currentPage * PAGE_SIZE + 1}
                {' – '}
                {Math.min((currentPage + 1) * PAGE_SIZE, filtered.length)}
                {' of '}{filtered.length}
              </span>

              <div>
                <button
                  disabled={currentPage === 0}
                  onClick={() => setPage((value) => Math.max(0, value - 1))}
                >
                  Previous
                </button>
                <span>Page {currentPage + 1} of {totalPages}</span>
                <button
                  disabled={currentPage >= totalPages - 1}
                  onClick={() =>
                    setPage((value) => Math.min(totalPages - 1, value + 1))
                  }
                >
                  Next
                </button>
              </div>
            </div>
          </section>
        </>
      )}
    </div>
  )
}
