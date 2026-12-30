import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  Activity,
  AlertCircle,
  CheckCircle2,
  Clock3,
  Eye,
  RefreshCw,
  Search,
  X,
  XCircle,
} from 'lucide-react'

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

const PAGE_SIZE = 10

function duration(execution: Execution) {
  if (!execution.startedAt) return '—'

  const start = new Date(execution.startedAt).getTime()
  const end = execution.finishedAt
    ? new Date(execution.finishedAt).getTime()
    : Date.now()

  if (!Number.isFinite(start) || !Number.isFinite(end)) return '—'

  const ms = Math.max(0, end - start)

  if (ms < 1000) return `${Math.round(ms)} ms`
  if (ms < 60000) return `${(ms / 1000).toFixed(2)} s`

  const minutes = Math.floor(ms / 60000)
  const seconds = Math.floor((ms % 60000) / 1000)
  return `${minutes}m ${seconds}s`
}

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

function StatusBadge({ status }: { status: string }) {
  return (
    <span className={`status-badge status-${status.toLowerCase()}`}>
      <span className="status-dot" />
      {status.toLowerCase()}
    </span>
  )
}

export default function ExecutionsPage() {
  const [executions, setExecutions] = useState<Execution[]>([])
  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [error, setError] = useState('')
  const [search, setSearch] = useState('')
  const [statusFilter, setStatusFilter] = useState('ALL')
  const [page, setPage] = useState(0)
  const [selected, setSelected] = useState<Execution | null>(null)

  const loadExecutions = useCallback(async (refresh = false) => {
    if (refresh) setRefreshing(true)
    else setLoading(true)

    try {
      const response = await fetch('/api/executions')

      if (!response.ok) {
        throw new Error(`Executions API returned HTTP ${response.status}`)
      }

      const data = await response.json()
      const records: Execution[] = Array.isArray(data)
        ? data
        : Array.isArray(data.content)
          ? data.content
          : []

      setExecutions(records)
      setError('')
    } catch (err) {
      setError(
        err instanceof Error ? err.message : 'Unable to load executions.',
      )
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  useEffect(() => {
    void loadExecutions()

    const interval = window.setInterval(() => {
      void loadExecutions(true)
    }, 5000)

    return () => window.clearInterval(interval)
  }, [loadExecutions])

  const filtered = useMemo(() => {
    const query = search.trim().toLowerCase()

    return executions.filter((execution) => {
      const matchesSearch =
        !query ||
        String(execution.id).includes(query) ||
        String(execution.jobId).includes(query)

      const matchesStatus =
        statusFilter === 'ALL' || execution.status === statusFilter

      return matchesSearch && matchesStatus
    })
  }, [executions, search, statusFilter])

  const counts = useMemo(() => ({
    total: executions.length,
    completed: executions.filter((e) => e.status === 'COMPLETED').length,
    failed: executions.filter((e) => e.status === 'FAILED').length,
    running: executions.filter((e) => e.status === 'RUNNING').length,
  }), [executions])

  const totalPages = Math.max(1, Math.ceil(filtered.length / PAGE_SIZE))
  const currentPage = Math.min(page, totalPages - 1)
  const visible = filtered.slice(
    currentPage * PAGE_SIZE,
    (currentPage + 1) * PAGE_SIZE,
  )

  function changeSearch(value: string) {
    setSearch(value)
    setPage(0)
  }

  function changeStatus(value: string) {
    setStatusFilter(value)
    setPage(0)
  }

  return (
    <div className="dashboard-content executions-page">
      <section className="page-heading">
        <div>
          <div className="eyebrow">
            <Activity size={13} />
            EXECUTION MONITORING
          </div>
          <h1>Execution History</h1>
          <p>Track execution attempts, outcomes, and runtime details.</p>
        </div>

        <button
          className="refresh-button"
          onClick={() => void loadExecutions(true)}
          disabled={refreshing}
        >
          <RefreshCw size={15} className={refreshing ? 'spin' : ''} />
          Refresh
        </button>
      </section>

      {error && (
        <div className="execution-error">
          <AlertCircle size={17} />
          <span>{error}</span>
          <button onClick={() => void loadExecutions(true)}>Retry</button>
        </div>
      )}

      <section className="execution-stat-grid">
        <div className="execution-stat-card">
          <div className="execution-stat-icon blue"><Activity size={19} /></div>
          <span>Total executions</span>
          <strong>{counts.total.toLocaleString('en-IN')}</strong>
          <small>Recorded attempts</small>
        </div>

        <div className="execution-stat-card">
          <div className="execution-stat-icon green"><CheckCircle2 size={19} /></div>
          <span>Completed</span>
          <strong>{counts.completed.toLocaleString('en-IN')}</strong>
          <small>Successful attempts</small>
        </div>

        <div className="execution-stat-card">
          <div className="execution-stat-icon red"><XCircle size={19} /></div>
          <span>Failed</span>
          <strong>{counts.failed.toLocaleString('en-IN')}</strong>
          <small>Unsuccessful attempts</small>
        </div>

        <div className="execution-stat-card">
          <div className="execution-stat-icon cyan"><Clock3 size={19} /></div>
          <span>Running</span>
          <strong>{counts.running.toLocaleString('en-IN')}</strong>
          <small>Currently executing</small>
        </div>
      </section>

      <section className="execution-history-panel">
        <div className="execution-panel-heading">
          <div>
            <h2>Execution records</h2>
            <p>{filtered.length} matching execution attempts</p>
          </div>
          <span className="execution-live-indicator">
            <span /> Auto-refresh: 5s
          </span>
        </div>

        <div className="execution-toolbar">
          <div className="execution-search">
            <Search size={16} />
            <input
              value={search}
              onChange={(event) => changeSearch(event.target.value)}
              placeholder="Search execution ID or job ID..."
            />
            {search && (
              <button onClick={() => changeSearch('')} aria-label="Clear search">
                <X size={15} />
              </button>
            )}
          </div>

          <select
            value={statusFilter}
            onChange={(event) => changeStatus(event.target.value)}
            aria-label="Filter by execution status"
          >
            <option value="ALL">All statuses</option>
            <option value="COMPLETED">Completed</option>
            <option value="FAILED">Failed</option>
            <option value="RUNNING">Running</option>
            <option value="PENDING">Pending</option>
            <option value="CANCELLED">Cancelled</option>
          </select>
        </div>

        <div className="table-container">
          <table className="jobs-table execution-table">
            <thead>
              <tr>
                <th>Execution</th>
                <th>Job ID</th>
                <th>Status</th>
                <th>Attempt</th>
                <th>Duration</th>
                <th>Started at</th>
                <th>Details</th>
              </tr>
            </thead>

            <tbody>
              {loading ? (
                <tr>
                  <td colSpan={7} className="execution-empty">
                    Loading execution history...
                  </td>
                </tr>
              ) : visible.length === 0 ? (
                <tr>
                  <td colSpan={7} className="execution-empty">
                    No execution records found.
                  </td>
                </tr>
              ) : (
                visible.map((execution) => (
                  <tr key={execution.id}>
                    <td className="execution-id">#{execution.id}</td>
                    <td>#{execution.jobId}</td>
                    <td><StatusBadge status={execution.status} /></td>
                    <td>#{execution.attemptNumber}</td>
                    <td>{duration(execution)}</td>
                    <td>{formatDate(execution.startedAt)}</td>
                    <td>
                      <button
                        className="execution-view-button"
                        onClick={() => setSelected(execution)}
                        aria-label={`View execution ${execution.id}`}
                      >
                        <Eye size={15} />
                        View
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
              onClick={() => setPage((value) => Math.min(totalPages - 1, value + 1))}
            >
              Next
            </button>
          </div>
        </div>
      </section>

      {selected && (
        <div
          className="execution-modal-overlay"
          onClick={() => setSelected(null)}
        >
          <section
            className="execution-modal"
            onClick={(event) => event.stopPropagation()}
          >
            <header>
              <div>
                <span className="eyebrow">EXECUTION DETAILS</span>
                <h2>Execution #{selected.id}</h2>
              </div>
              <button onClick={() => setSelected(null)} aria-label="Close details">
                <X size={19} />
              </button>
            </header>

            <div className="execution-detail-grid">
              <div><span>Execution ID</span><strong>#{selected.id}</strong></div>
              <div><span>Job ID</span><strong>#{selected.jobId}</strong></div>
              <div><span>Status</span><StatusBadge status={selected.status} /></div>
              <div><span>Attempt number</span><strong>{selected.attemptNumber}</strong></div>
              <div><span>Duration</span><strong>{duration(selected)}</strong></div>
              <div><span>Started at</span><strong>{formatDate(selected.startedAt)}</strong></div>
              <div><span>Finished at</span><strong>{formatDate(selected.finishedAt)}</strong></div>
            </div>

            {selected.errorMessage ? (
              <div className="execution-error-detail">
                <strong><AlertCircle size={15} /> Failure message</strong>
                <p>{selected.errorMessage}</p>
              </div>
            ) : (
              <div className="execution-success-detail">
                <CheckCircle2 size={16} />
                No error message was recorded for this attempt.
              </div>
            )}

            <footer>
              <button onClick={() => setSelected(null)}>Close</button>
            </footer>
          </section>
        </div>
      )}
    </div>
  )
}