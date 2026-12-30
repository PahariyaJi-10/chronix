
import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  AlertCircle,
  AlertTriangle,
  CheckCircle2,
  Clock3,
  Eye,
  RefreshCw,
  RotateCcw,
  Search,
  X,
  XCircle,
} from 'lucide-react'

interface DeadLetterJob {
  id: number
  jobId: number
  jobName: string
  attemptCount: number
  errorMessage: string | null
  payload: string | null
  failedAt: string
}

function formatDate(value: string | null) {
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime())
    ? value
    : date.toLocaleString('en-IN', {
        dateStyle: 'medium',
        timeStyle: 'short',
      })
}

export default function DLQPage() {
  const [jobs, setJobs] = useState<DeadLetterJob[]>([])
  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [error, setError] = useState('')
  const [search, setSearch] = useState('')
  const [selectedJob, setSelectedJob] = useState<DeadLetterJob | null>(null)
  const [reprocessingId, setReprocessingId] = useState<number | null>(null)
  const [notice, setNotice] = useState('')

  const loadJobs = useCallback(async (refresh = false) => {
    if (refresh) setRefreshing(true)
    else setLoading(true)

    setError('')
    try {
      const response = await fetch('/api/dead-letter-jobs')
      if (!response.ok) {
        throw new Error(`DLQ API returned HTTP ${response.status}`)
      }

      const data: DeadLetterJob[] = await response.json()
      setJobs(Array.isArray(data) ? data : [])
    } catch (err) {
      setError(
        err instanceof Error ? err.message : 'Unable to load dead-letter jobs.',
      )
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  useEffect(() => {
    void loadJobs()
  }, [loadJobs])

  const filteredJobs = useMemo(() => {
    const query = search.trim().toLowerCase()
    if (!query) return jobs

    return jobs.filter((job) =>
      [
        job.id,
        job.jobId,
        job.jobName,
        job.errorMessage,
        job.attemptCount,
      ]
        .join(' ')
        .toLowerCase()
        .includes(query),
    )
  }, [jobs, search])

  const totalAttempts = jobs.reduce(
    (total, job) => total + (job.attemptCount || 0),
    0,
  )

  async function reprocessJob(job: DeadLetterJob) {
    const confirmed = window.confirm(
      `Reprocess "${job.jobName}" (Job #${job.jobId})? The job will be moved back to PENDING.`,
    )
    if (!confirmed) return

    setReprocessingId(job.id)
    setNotice('')
    setError('')

    try {
      const response = await fetch(
        `/api/dead-letter-jobs/${job.id}/reprocess`,
        { method: 'POST' },
      )

      if (!response.ok) {
        const message = await response.text()
        throw new Error(
          message || `Reprocess request failed with HTTP ${response.status}`,
        )
      }

      setJobs((current) => current.filter((item) => item.id !== job.id))
      setSelectedJob((current) => current?.id === job.id ? null : current)
      setNotice(`${job.jobName} was moved back to the job queue.`)
    } catch (err) {
      setError(
        err instanceof Error ? err.message : 'Unable to reprocess this job.',
      )
    } finally {
      setReprocessingId(null)
    }
  }

  return (
    <div className="dashboard-content dlq-page">
      <section className="page-heading">
        <div>
          <div className="eyebrow">
            <AlertTriangle size={13} />
            FAILURE MANAGEMENT
          </div>
          <h1>Dead Letter Queue</h1>
          <p>
            Inspect permanently failed jobs and safely send them back for
            processing.
          </p>
        </div>

        <div className="heading-actions">
          <span className="last-updated">
            <Clock3 size={14} />
            Live backend data
          </span>
          <button
            className="refresh-button"
            onClick={() => void loadJobs(true)}
            disabled={refreshing}
          >
            <RefreshCw size={15} className={refreshing ? 'spinning' : ''} />
            {refreshing ? 'Refreshing' : 'Refresh'}
          </button>
        </div>
      </section>

      {error && (
        <div className="error-banner">
          <AlertCircle size={18} />
          <div>
            <strong>Something went wrong</strong>
            <span>{error}</span>
          </div>
          <button onClick={() => void loadJobs(true)}>Try again</button>
        </div>
      )}

      {notice && (
        <div className="dlq-success-banner">
          <CheckCircle2 size={18} />
          <span>{notice}</span>
          <button onClick={() => setNotice('')} aria-label="Dismiss">
            <X size={16} />
          </button>
        </div>
      )}

      <section className="metrics-grid dlq-metrics">
        <article className="metric-card">
          <div className="metric-top">
            <span className="metric-label">Dead-lettered jobs</span>
            <div className="metric-icon red">
              <AlertCircle size={19} />
            </div>
          </div>
          <div className="metric-value">
            {loading ? '—' : jobs.length.toLocaleString('en-IN')}
          </div>
          <div className="metric-foot">
            <span className="metric-neutral">Awaiting manual action</span>
          </div>
        </article>

        <article className="metric-card">
          <div className="metric-top">
            <span className="metric-label">Total failed attempts</span>
            <div className="metric-icon purple">
              <RotateCcw size={19} />
            </div>
          </div>
          <div className="metric-value">
            {loading ? '—' : totalAttempts.toLocaleString('en-IN')}
          </div>
          <div className="metric-foot">
            <span className="metric-neutral">Across all DLQ records</span>
          </div>
        </article>

        <article className="metric-card">
          <div className="metric-top">
            <span className="metric-label">Highest retry count</span>
            <div className="metric-icon orange">
              <XCircle size={19} />
            </div>
          </div>
          <div className="metric-value">
            {loading
              ? '—'
              : jobs.length
                ? Math.max(...jobs.map((job) => job.attemptCount || 0))
                : 0}
          </div>
          <div className="metric-foot">
            <span className="metric-neutral">Attempts on one job</span>
          </div>
        </article>
      </section>

      <section className="jobs-panel dlq-panel">
        <div className="jobs-heading">
          <div>
            <h2>Failed jobs</h2>
            <p>Jobs that exhausted their retry attempts.</p>
          </div>
          <span className="dlq-record-count">
            {filteredJobs.length} records
          </span>
        </div>

        <div className="dlq-toolbar">
          <div className="execution-search dlq-search">
            <Search size={16} />
            <input
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              placeholder="Search job name, job ID, error..."
            />
          </div>
        </div>

        <div className="table-container">
          <table className="jobs-table dlq-table">
            <thead>
              <tr>
                <th>JOB</th>
                <th>ATTEMPTS</th>
                <th>FAILURE TIME</th>
                <th>STATUS</th>
                <th>ACTIONS</th>
              </tr>
            </thead>
            <tbody>
              {loading ? (
                <tr>
                  <td colSpan={5} className="dlq-empty">
                    Loading dead-letter jobs...
                  </td>
                </tr>
              ) : filteredJobs.length === 0 ? (
                <tr>
                  <td colSpan={5} className="dlq-empty">
                    <CheckCircle2 size={22} />
                    <strong>
                      {jobs.length === 0
                        ? 'Dead Letter Queue is empty'
                        : 'No matching jobs found'}
                    </strong>
                    <span>
                      {jobs.length === 0
                        ? 'There are no jobs awaiting DLQ action.'
                        : 'Try another search term.'}
                    </span>
                  </td>
                </tr>
              ) : (
                filteredJobs.map((job) => (
                  <tr key={job.id}>
                    <td>
                      <div className="dlq-job-cell">
                        <strong>{job.jobName || `Job #${job.jobId}`}</strong>
                        <span>Job #{job.jobId} · DLQ #{job.id}</span>
                      </div>
                    </td>
                    <td>
                      <span className="dlq-attempt-count">
                        {job.attemptCount ?? 0} attempts
                      </span>
                    </td>
                    <td className="dlq-date">{formatDate(job.failedAt)}</td>
                    <td>
                      <span className="status-badge status-failed">
                        <span className="status-dot" />
                        dead-lettered
                      </span>
                    </td>
                    <td>
                      <div className="dlq-actions">
                        <button
                          className="dlq-icon-button"
                          title="View failure details"
                          aria-label={`View ${job.jobName} details`}
                          onClick={() => setSelectedJob(job)}
                        >
                          <Eye size={16} />
                        </button>
                        <button
                          className="dlq-reprocess-button"
                          onClick={() => void reprocessJob(job)}
                          disabled={reprocessingId !== null}
                        >
                          <RotateCcw
                            size={14}
                            className={
                              reprocessingId === job.id ? 'spinning' : ''
                            }
                          />
                          {reprocessingId === job.id
                            ? 'Reprocessing'
                            : 'Reprocess'}
                        </button>
                      </div>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </section>

      {selectedJob && (
        <div
          className="modal-overlay dlq-modal-overlay"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) setSelectedJob(null)
          }}
        >
          <section
            className="modal-content dlq-detail-modal"
            role="dialog"
            aria-modal="true"
            aria-labelledby="dlq-detail-title"
          >
            <div className="dlq-modal-heading">
              <div>
                <div className="eyebrow">
                  <AlertTriangle size={13} />
                  FAILURE DETAILS
                </div>
                <h2 id="dlq-detail-title">
                  {selectedJob.jobName || `Job #${selectedJob.jobId}`}
                </h2>
                <p>Job #{selectedJob.jobId} · DLQ #{selectedJob.id}</p>
              </div>
              <button
                className="dlq-icon-button"
                onClick={() => setSelectedJob(null)}
                aria-label="Close details"
              >
                <X size={18} />
              </button>
            </div>

            <div className="dlq-detail-grid">
              <div>
                <span>Attempt count</span>
                <strong>{selectedJob.attemptCount ?? 0}</strong>
              </div>
              <div>
                <span>Failed at</span>
                <strong>{formatDate(selectedJob.failedAt)}</strong>
              </div>
            </div>

            <div className="dlq-detail-section">
              <h3>
                <AlertCircle size={15} />
                Error message
              </h3>
              <pre className="dlq-code-block">
                {selectedJob.errorMessage || 'No error message was recorded.'}
              </pre>
            </div>

            <div className="dlq-detail-section">
              <h3>Original payload</h3>
              <pre className="dlq-code-block">
                {selectedJob.payload || 'No payload was recorded.'}
              </pre>
            </div>

            <div className="dlq-modal-footer">
              <button
                className="refresh-button"
                onClick={() => setSelectedJob(null)}
              >
                Close
              </button>
              <button
                className="dlq-reprocess-button"
                disabled={reprocessingId !== null}
                onClick={() => void reprocessJob(selectedJob)}
              >
                <RotateCcw size={15} />
                Reprocess job
              </button>
            </div>
          </section>
        </div>
      )}
    </div>
  )
}
