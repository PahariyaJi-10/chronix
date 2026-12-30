
import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  Activity,
  AlertCircle,
  ArrowDownUp,
  CalendarDays,
  CheckCircle2,
  Clock3,
  FileText,
  Filter,
  RefreshCw,
  Search,
  ShieldCheck,
  XCircle,
} from 'lucide-react'

interface AuditLog {
  id: number
  jobId: number
  jobName: string
  action: string
  message: string
  createdAt: string
}

const PAGE_SIZE = 10

const actionLabels: Record<string, string> = {
  JOB_CREATED: 'Job created',
  JOB_UPDATED: 'Job updated',
  JOB_CANCELLED: 'Job cancelled',
  JOB_PAUSED: 'Job paused',
  JOB_RESUMED: 'Job resumed',
  JOB_RETRY_REQUESTED: 'Retry requested',
  JOB_STARTED: 'Job started',
  JOB_COMPLETED: 'Job completed',
  JOB_FAILED: 'Job failed',
  JOB_MOVED_TO_DLQ: 'Moved to DLQ',
  JOB_REPROCESSED: 'Job reprocessed',
  JOB_DELETED: 'Job deleted',
}

function formatDate(value: string) {
  if (!value) return '—'

  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value

  return date.toLocaleString('en-IN', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  })
}

function formatRelativeTime(value: string) {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return 'Unknown time'

  const seconds = Math.floor((Date.now() - date.getTime()) / 1000)

  if (seconds < 60) return 'Just now'
  if (seconds < 3600) return `${Math.floor(seconds / 60)} min ago`
  if (seconds < 86400) return `${Math.floor(seconds / 3600)} hr ago`
  if (seconds < 604800) return `${Math.floor(seconds / 86400)} days ago`

  return date.toLocaleDateString('en-IN', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
  })
}

function getActionClass(action: string) {
  if (action.includes('COMPLETED') || action.includes('CREATED') || action.includes('RESUMED')) {
    return 'audit-success'
  }

  if (action.includes('FAILED') || action.includes('CANCELLED') || action.includes('DELETED')) {
    return 'audit-danger'
  }

  if (action.includes('DLQ')) return 'audit-warning'

  if (action.includes('STARTED') || action.includes('RETRY')) {
    return 'audit-info'
  }

  return 'audit-neutral'
}

function getActionIcon(action: string) {
  if (action.includes('COMPLETED') || action.includes('CREATED')) {
    return <CheckCircle2 size={16} />
  }

  if (action.includes('FAILED') || action.includes('CANCELLED') || action.includes('DELETED')) {
    return <XCircle size={16} />
  }

  if (action.includes('DLQ')) return <AlertCircle size={16} />

  return <Activity size={16} />
}

function AuditLogsPage() {
  const [logs, setLogs] = useState<AuditLog[]>([])
  const [search, setSearch] = useState('')
  const [actionFilter, setActionFilter] = useState('ALL')
  const [jobFilter, setJobFilter] = useState('ALL')
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [error, setError] = useState('')
  const [lastUpdated, setLastUpdated] = useState<Date | null>(null)

  const loadLogs = useCallback(async (manual = false) => {
    if (manual) setRefreshing(true)
    else setLoading(true)

    setError('')

    try {
      const response = await fetch('/api/audit-logs')

      if (!response.ok) {
        throw new Error(`Unable to load audit logs (${response.status})`)
      }

      const data: AuditLog[] = await response.json()

      setLogs(Array.isArray(data) ? data : [])
      setLastUpdated(new Date())
    } catch (err) {
      setError(
        err instanceof Error ? err.message : 'Something went wrong while loading audit logs.',
      )
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  useEffect(() => {
    void loadLogs()
  }, [loadLogs])

  const jobs = useMemo(() => {
    const uniqueJobs = new Map<number, string>()

    logs.forEach((log) => {
      uniqueJobs.set(log.jobId, log.jobName || `Job #${log.jobId}`)
    })

    return Array.from(uniqueJobs.entries()).sort((a, b) => a[0] - b[0])
  }, [logs])

  const filteredLogs = useMemo(() => {
    const query = search.trim().toLowerCase()

    return logs.filter((log) => {
      const matchesSearch =
        !query ||
        String(log.id).includes(query) ||
        String(log.jobId).includes(query) ||
        (log.jobName || '').toLowerCase().includes(query) ||
        (log.message || '').toLowerCase().includes(query) ||
        (log.action || '').toLowerCase().includes(query)

      const matchesAction =
        actionFilter === 'ALL' || log.action === actionFilter

      const matchesJob =
        jobFilter === 'ALL' || String(log.jobId) === jobFilter

      return matchesSearch && matchesAction && matchesJob
    })
  }, [logs, search, actionFilter, jobFilter])

  const totalPages = Math.max(1, Math.ceil(filteredLogs.length / PAGE_SIZE))
  const safePage = Math.min(page, totalPages - 1)

  const paginatedLogs = filteredLogs.slice(
    safePage * PAGE_SIZE,
    (safePage + 1) * PAGE_SIZE,
  )

  const today = new Date().toDateString()

  const todayCount = logs.filter(
    (log) => new Date(log.createdAt).toDateString() === today,
  ).length

  const jobChanges = logs.filter((log) =>
    ['JOB_CREATED', 'JOB_UPDATED', 'JOB_DELETED'].includes(log.action),
  ).length

  const executionEvents = logs.filter((log) =>
    ['JOB_STARTED', 'JOB_COMPLETED', 'JOB_FAILED'].includes(log.action),
  ).length

  const uniqueActions = Array.from(new Set(logs.map((log) => log.action))).sort()

  const updateSearch = (value: string) => {
    setSearch(value)
    setPage(0)
  }

  const updateAction = (value: string) => {
    setActionFilter(value)
    setPage(0)
  }

  const updateJob = (value: string) => {
    setJobFilter(value)
    setPage(0)
  }

  return (
    <div className="dashboard-content audit-page">
      <section className="page-heading audit-page-heading">
        <div>
          <div className="eyebrow">
            <ShieldCheck size={13} />
            SYSTEM ACTIVITY
          </div>

          <h1>Audit Logs</h1>

          <p>
            Track job lifecycle events and review the activity history of your
            distributed scheduler.
          </p>
        </div>

        <div className="heading-actions">
          {lastUpdated && (
            <span className="last-updated">
              <Clock3 size={14} />
              Updated {lastUpdated.toLocaleTimeString('en-IN')}
            </span>
          )}

          <button
            className="refresh-button"
            onClick={() => void loadLogs(true)}
            disabled={refreshing}
          >
            <RefreshCw
              size={15}
              className={refreshing ? 'spinning' : ''}
            />
            {refreshing ? 'Refreshing' : 'Refresh'}
          </button>
        </div>
      </section>

      {error && (
        <div className="error-banner">
          <AlertCircle size={18} />
          <div>
            <strong>Unable to load audit logs</strong>
            <span>{error}</span>
          </div>
          <button onClick={() => void loadLogs(true)}>Try again</button>
        </div>
      )}

      <section className="audit-metrics-grid">
        <article className="audit-metric-card">
          <div className="audit-metric-top">
            <span>Total events</span>
            <div className="audit-metric-icon purple">
              <FileText size={19} />
            </div>
          </div>
          <strong>{loading ? '—' : logs.length.toLocaleString('en-IN')}</strong>
          <span className="audit-metric-foot">Recorded audit events</span>
        </article>

        <article className="audit-metric-card">
          <div className="audit-metric-top">
            <span>Today's activity</span>
            <div className="audit-metric-icon blue">
              <CalendarDays size={19} />
            </div>
          </div>
          <strong>{loading ? '—' : todayCount.toLocaleString('en-IN')}</strong>
          <span className="audit-metric-foot">Events recorded today</span>
        </article>

        <article className="audit-metric-card">
          <div className="audit-metric-top">
            <span>Job changes</span>
            <div className="audit-metric-icon green">
              <ArrowDownUp size={19} />
            </div>
          </div>
          <strong>{loading ? '—' : jobChanges.toLocaleString('en-IN')}</strong>
          <span className="audit-metric-foot">Created, updated and deleted</span>
        </article>

        <article className="audit-metric-card">
          <div className="audit-metric-top">
            <span>Execution events</span>
            <div className="audit-metric-icon orange">
              <Activity size={19} />
            </div>
          </div>
          <strong>{loading ? '—' : executionEvents.toLocaleString('en-IN')}</strong>
          <span className="audit-metric-foot">Started, completed and failed</span>
        </article>
      </section>

      <section className="audit-panel">
        <div className="audit-panel-heading">
          <div>
            <h2>Activity history</h2>
            <p>Chronological record of events across your jobs.</p>
          </div>

          <span className="audit-total-badge">
            {filteredLogs.length} events
          </span>
        </div>

        <div className="audit-toolbar">
          <div className="audit-search">
            <Search size={16} />
            <input
              value={search}
              onChange={(event) => updateSearch(event.target.value)}
              placeholder="Search job, ID, message or action..."
            />
          </div>

          <div className="audit-filter">
            <Filter size={15} />
            <select
              value={actionFilter}
              onChange={(event) => updateAction(event.target.value)}
            >
              <option value="ALL">All actions</option>
              {uniqueActions.map((action) => (
                <option key={action} value={action}>
                  {actionLabels[action] || action.replaceAll('_', ' ')}
                </option>
              ))}
            </select>
          </div>

          <div className="audit-filter">
            <select
              value={jobFilter}
              onChange={(event) => updateJob(event.target.value)}
            >
              <option value="ALL">All jobs</option>
              {jobs.map(([id, name]) => (
                <option key={id} value={String(id)}>
                  #{id} — {name}
                </option>
              ))}
            </select>
          </div>
        </div>

        {loading ? (
          <div className="audit-state">
            <RefreshCw size={24} className="spinning" />
            <strong>Loading activity history...</strong>
            <span>Fetching events from Chronix.</span>
          </div>
        ) : paginatedLogs.length === 0 ? (
          <div className="audit-state">
            <FileText size={30} />
            <strong>
              {logs.length === 0 ? 'No audit events yet' : 'No matching events'}
            </strong>
            <span>
              {logs.length === 0
                ? 'Activity will appear here as jobs are created and executed.'
                : 'Try changing your search or filters.'}
            </span>
            {(search || actionFilter !== 'ALL' || jobFilter !== 'ALL') && (
              <button
                className="audit-clear-button"
                onClick={() => {
                  setSearch('')
                  setActionFilter('ALL')
                  setJobFilter('ALL')
                  setPage(0)
                }}
              >
                Clear filters
              </button>
            )}
          </div>
        ) : (
          <>
            <div className="audit-timeline">
              {paginatedLogs.map((log) => (
                <article className="audit-event" key={log.id}>
                  <div
                    className={`audit-event-icon ${getActionClass(log.action)}`}
                  >
                    {getActionIcon(log.action)}
                  </div>

                  <div className="audit-event-content">
                    <div className="audit-event-heading">
                      <div>
                        <strong>
                          {actionLabels[log.action] ||
                            log.action.replaceAll('_', ' ')}
                        </strong>
                        <span className="audit-job-reference">
                          {log.jobName || 'Unknown job'} · #{log.jobId}
                        </span>
                      </div>

                      <span className="audit-event-relative">
                        {formatRelativeTime(log.createdAt)}
                      </span>
                    </div>

                    <p>{log.message || 'No additional details provided.'}</p>

                    <div className="audit-event-meta">
                      <span>Event #{log.id}</span>
                      <span>
                        <Clock3 size={12} />
                        {formatDate(log.createdAt)}
                      </span>
                      <span className={`audit-action-tag ${getActionClass(log.action)}`}>
                        {log.action}
                      </span>
                    </div>
                  </div>
                </article>
              ))}
            </div>

            <div className="audit-pagination">
              <span>
                Showing {safePage * PAGE_SIZE + 1}–
                {Math.min((safePage + 1) * PAGE_SIZE, filteredLogs.length)} of{' '}
                {filteredLogs.length} events
              </span>

              <div>
                <button
                  disabled={safePage === 0}
                  onClick={() => setPage((current) => Math.max(0, current - 1))}
                >
                  Previous
                </button>

                <span>
                  Page {safePage + 1} of {totalPages}
                </span>

                <button
                  disabled={safePage >= totalPages - 1}
                  onClick={() =>
                    setPage((current) => Math.min(totalPages - 1, current + 1))
                  }
                >
                  Next
                </button>
              </div>
            </div>
          </>
        )}
      </section>
    </div>
  )
}

export default AuditLogsPage
