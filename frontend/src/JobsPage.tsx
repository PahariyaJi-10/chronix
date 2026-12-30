
import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type FormEvent,
} from 'react'
import {
  AlertCircle,
  Ban,
  CalendarClock,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Eye,
  Pause,
  Pencil,
  Play,
  Plus,
  RefreshCw,
  RotateCcw,
  Search,
  SlidersHorizontal,
  Trash2,
  Workflow,
  X,
} from 'lucide-react'

type JobStatus =
  | 'PENDING'
  | 'RUNNING'
  | 'COMPLETED'
  | 'FAILED'
  | 'CANCELLED'
  | 'PAUSED'

type JobType = 'EMAIL' | 'SMS' | 'REPORT' | 'BACKUP'
type JobPriority = 'HIGH' | 'MEDIUM' | 'LOW'
type ScheduleType = 'ONE_TIME' | 'DAILY' | 'HOURLY' | 'CRON'

interface Job {
  id: number
  name: string
  type: string | null
  status: JobStatus
  priority: string | null
  scheduledAt?: string | null
  payload?: string | null
  scheduleType: string | null
  cronExpression?: string | null
  dependsOnJobId?: number | null
  tags?: string | null
  rateLimit?: number | null
  rateLimitWindowSeconds?: number | null
  maxConcurrentExecutions?: number | null
}

interface JobsResponse {
  content?: Job[]
  totalElements?: number
  totalPages?: number
  number?: number
  size?: number
}

interface JobForm {
  name: string
  type: JobType
  priority: JobPriority
  scheduledAt: string
  payload: string
  scheduleType: ScheduleType
  cronExpression: string
  dependsOnJobId: string
  tags: string
  rateLimit: string
  rateLimitWindowSeconds: string
  maxConcurrentExecutions: string
}

const initialFilters = {
  search: '',
  tag: '',
  status: '',
  priority: '',
  type: '',
  scheduleType: '',
}

function getDefaultScheduledAt() {
  const date = new Date(Date.now() + 10 * 60 * 1000)
  const offset = date.getTimezoneOffset() * 60 * 1000

  return new Date(date.getTime() - offset).toISOString().slice(0, 16)
}

function toDateTimeInput(value?: string | null) {
  if (!value) return ''

  return value.slice(0, 16)
}

function formatDate(value?: string | null) {
  if (!value) return '—'

  const date = new Date(value)

  if (Number.isNaN(date.getTime())) {
    return value
  }

  return date.toLocaleString()
}

function createInitialForm(): JobForm {
  return {
    name: '',
    type: 'EMAIL',
    priority: 'MEDIUM',
    scheduledAt: getDefaultScheduledAt(),
    payload: '',
    scheduleType: 'ONE_TIME',
    cronExpression: '',
    dependsOnJobId: '',
    tags: '',
    rateLimit: '',
    rateLimitWindowSeconds: '',
    maxConcurrentExecutions: '1',
  }
}

function formFromJob(job: Job): JobForm {
  return {
    name: job.name,
    type: (job.type || 'EMAIL') as JobType,
    priority: (job.priority || 'MEDIUM') as JobPriority,
    scheduledAt: toDateTimeInput(job.scheduledAt),
    payload: job.payload || '',
    scheduleType: (job.scheduleType || 'ONE_TIME') as ScheduleType,
    cronExpression: job.cronExpression || '',
    dependsOnJobId: job.dependsOnJobId
      ? String(job.dependsOnJobId)
      : '',
    tags: job.tags || '',
    rateLimit: job.rateLimit != null
      ? String(job.rateLimit)
      : '',
    rateLimitWindowSeconds: job.rateLimitWindowSeconds != null
      ? String(job.rateLimitWindowSeconds)
      : '',
    maxConcurrentExecutions:
      job.maxConcurrentExecutions != null
        ? String(job.maxConcurrentExecutions)
        : '1',
  }
}

async function readApiError(response: Response) {
  const result = await response.json().catch(() => null)

  const message =
    result?.message ||
    result?.detail ||
    result?.error ||
    `Request failed (HTTP ${response.status}).`

  return typeof message === 'string'
    ? message
    : 'The request could not be completed.'
}

function StatusBadge({ status }: { status: string }) {
  return (
    <span className={`status-badge status-${status.toLowerCase()}`}>
      <span className="status-dot" />
      {status.toLowerCase()}
    </span>
  )
}

function PriorityBadge({ priority }: { priority: string | null }) {
  if (!priority) return <span className="muted">—</span>

  return (
    <span className={`priority-badge priority-${priority.toLowerCase()}`}>
      {priority.toLowerCase()}
    </span>
  )
}

export default function JobsPage() {
  const [jobs, setJobs] = useState<Job[]>([])
  const [filters, setFilters] = useState(initialFilters)
  const [appliedFilters, setAppliedFilters] = useState(initialFilters)

  const [page, setPage] = useState(0)
  const [size] = useState(10)

  const [sortBy, setSortBy] = useState('id')
  const [direction, setDirection] = useState('desc')

  const [totalElements, setTotalElements] = useState(0)
  const [totalPages, setTotalPages] = useState(0)

  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

  const [lastRefreshed, setLastRefreshed] = useState<Date | null>(null)
  const refreshingRef = useRef(false)

  const [createModalOpen, setCreateModalOpen] = useState(false)
  const [form, setForm] = useState<JobForm>(createInitialForm)
  const [creating, setCreating] = useState(false)
  const [createError, setCreateError] = useState('')
  const [successMessage, setSuccessMessage] = useState('')
  const [editingJobId, setEditingJobId] = useState<number | null>(null)

  const [selectedJob, setSelectedJob] = useState<Job | null>(null)
  const [detailsOpen, setDetailsOpen] = useState(false)
  const [detailsLoading, setDetailsLoading] = useState(false)
  const [detailsError, setDetailsError] = useState('')

  const [actionLoading, setActionLoading] = useState(false)

  const loadJobs = useCallback(
    async (signal?: AbortSignal, silent = false) => {
      if (silent && refreshingRef.current) return

      if (silent) {
        refreshingRef.current = true
      } else {
        setLoading(true)
        setError('')
      }

      try {
        const params = new URLSearchParams({
          page: String(page),
          size: String(size),
          sortBy,
          direction,
        })

        Object.entries(appliedFilters).forEach(([key, value]) => {
          if (value.trim()) {
            params.set(key, value.trim())
          }
        })

        const response = await fetch(`/api/jobs?${params.toString()}`, {
          signal,
        })

        if (!response.ok) {
          throw new Error(`Jobs API returned HTTP ${response.status}`)
        }

        const data: JobsResponse = await response.json()

        setJobs(data.content ?? [])
        setTotalElements(data.totalElements ?? 0)
        setTotalPages(data.totalPages ?? 0)
        setLastRefreshed(new Date())
      } catch (err) {
        if (err instanceof Error && err.name === 'AbortError') {
          return
        }

        if (!silent) {
          setError(
            err instanceof Error ? err.message : 'Unable to load jobs.',
          )
          setJobs([])
          setTotalElements(0)
          setTotalPages(0)
        }
      } finally {
        if (silent) {
          refreshingRef.current = false
        } else if (!signal?.aborted) {
          setLoading(false)
        }
      }
    },
    [page, size, sortBy, direction, appliedFilters],
  )

  useEffect(() => {
    const controller = new AbortController()
    void loadJobs(controller.signal)

    return () => controller.abort()
  }, [loadJobs])

  useEffect(() => {
    const interval = window.setInterval(() => {
      void loadJobs(undefined, true)
    }, 5000)

    return () => window.clearInterval(interval)
  }, [loadJobs])

  function applyFilters(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setPage(0)
    setAppliedFilters({ ...filters })
  }

  function clearFilters() {
    setFilters({ ...initialFilters })
    setAppliedFilters({ ...initialFilters })
    setPage(0)
  }

  function updateFilter(key: keyof typeof filters, value: string) {
    setFilters((current) => ({
      ...current,
      [key]: value,
    }))
  }

  function updateForm<K extends keyof JobForm>(key: K, value: JobForm[K]) {
    setForm((current) => ({
      ...current,
      [key]: value,
    }))
  }

  function openCreateModal() {
    setEditingJobId(null)
    setForm(createInitialForm())
    setCreateError('')
    setSuccessMessage('')
    setCreateModalOpen(true)
  }

  function closeCreateModal() {
    if (creating) return

    setCreateModalOpen(false)
    setCreateError('')
    setEditingJobId(null)
  }

  async function openJobDetails(jobId: number) {
    setDetailsOpen(true)
    setDetailsLoading(true)
    setDetailsError('')
    setSelectedJob(null)

    try {
      const response = await fetch(`/api/jobs/${jobId}`)

      if (!response.ok) {
        throw new Error(await readApiError(response))
      }

      const job: Job = await response.json()
      setSelectedJob(job)
    } catch (err) {
      setDetailsError(
        err instanceof Error
          ? err.message
          : 'Unable to load job details.',
      )
    } finally {
      setDetailsLoading(false)
    }
  }

  function closeDetails() {
    if (actionLoading) return

    setDetailsOpen(false)
    setSelectedJob(null)
    setDetailsError('')
  }

  function canEdit(job: Job) {
    return (
      job.status === 'PENDING' &&
      Boolean(job.scheduledAt) &&
      new Date(job.scheduledAt!).getTime() > Date.now()
    )
  }

  function startEditing(job: Job) {
    if (!canEdit(job)) return

    setEditingJobId(job.id)
    setForm(formFromJob(job))
    setCreateError('')
    setDetailsOpen(false)
    setCreateModalOpen(true)
  }

  async function submitJob(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setCreateError('')
    setSuccessMessage('')

    if (form.scheduleType === 'CRON' && !form.cronExpression.trim()) {
      setCreateError('Please enter a cron expression.')
      return
    }

    if (!form.scheduledAt) {
      setCreateError('Please select a scheduled time.')
      return
    }

    if (new Date(form.scheduledAt).getTime() < Date.now()) {
      setCreateError('Scheduled time must be in the present or future.')
      return
    }

    const optionalPositiveNumber = (value: string) => {
      if (!value.trim()) return null

      const number = Number(value)

      return Number.isInteger(number) && number >= 1
        ? number
        : null
    }

    const optionalFields = [
      { label: 'Dependency job ID', value: form.dependsOnJobId },
      { label: 'Rate limit', value: form.rateLimit },
      {
        label: 'Rate limit window',
        value: form.rateLimitWindowSeconds,
      },
      {
        label: 'Maximum concurrent executions',
        value: form.maxConcurrentExecutions,
      },
    ]

    for (const field of optionalFields) {
      if (
        field.value.trim() &&
        optionalPositiveNumber(field.value) === null
      ) {
        setCreateError(`${field.label} must be a positive whole number.`)
        return
      }
    }

    if (
      Boolean(form.rateLimit.trim()) !==
      Boolean(form.rateLimitWindowSeconds.trim())
    ) {
      setCreateError(
        'Enter both the rate limit and its time window, or leave both empty.',
      )
      return
    }

    const payload = {
      name: form.name.trim(),
      type: form.type,
      priority: form.priority,
      scheduledAt: form.scheduledAt,
      payload: form.payload,
      scheduleType: form.scheduleType,
      cronExpression:
        form.scheduleType === 'CRON'
          ? form.cronExpression.trim()
          : null,
      dependsOnJobId: form.dependsOnJobId
        ? Number(form.dependsOnJobId)
        : null,
      tags: form.tags.trim() || null,
      rateLimit: optionalPositiveNumber(form.rateLimit),
      rateLimitWindowSeconds: optionalPositiveNumber(
        form.rateLimitWindowSeconds,
      ),
      maxConcurrentExecutions: optionalPositiveNumber(
        form.maxConcurrentExecutions,
      ),
    }

    setCreating(true)

    try {
      const isEditing = editingJobId !== null
      const url = isEditing
        ? `/api/jobs/${editingJobId}`
        : '/api/jobs'

      const response = await fetch(url, {
        method: isEditing ? 'PUT' : 'POST',
        headers: {
          'Content-Type': 'application/json',
        },
        body: JSON.stringify(payload),
      })

      if (!response.ok) {
        throw new Error(await readApiError(response))
      }

      setCreateModalOpen(false)
      setForm(createInitialForm())
      setCreateError('')
      setEditingJobId(null)

      setSuccessMessage(
        isEditing
          ? `Job #${editingJobId} updated successfully.`
          : 'Job created successfully.',
      )

      if (page === 0) {
        await loadJobs()
      } else {
        setPage(0)
      }
    } catch (err) {
      setCreateError(
        err instanceof Error
          ? err.message
          : 'Something went wrong while saving the job.',
      )
    } finally {
      setCreating(false)
    }
  }

  async function performJobAction(
    action: 'pause' | 'resume' | 'retry' | 'cancel' | 'delete',
    job: Job,
  ) {
    if (actionLoading) return

    const confirmationMessages: Record<string, string> = {
      cancel: `Cancel job #${job.id} (${job.name})?`,
      delete:
        `Delete job #${job.id} (${job.name})?\n\n` +
        'This removes the job from the active jobs list. ' +
        'Its execution history and audit records are preserved.',
    }

    if (
      confirmationMessages[action] &&
      !window.confirm(confirmationMessages[action])
    ) {
      return
    }

    const config = {
      pause: {
        method: 'POST',
        path: `/api/jobs/${job.id}/pause`,
        success: 'paused',
      },
      resume: {
        method: 'POST',
        path: `/api/jobs/${job.id}/resume`,
        success: 'resumed',
      },
      retry: {
        method: 'POST',
        path: `/api/jobs/${job.id}/retry`,
        success: 'queued for retry',
      },
      cancel: {
        method: 'DELETE',
        path: `/api/jobs/${job.id}/cancel`,
        success: 'cancelled',
      },
      delete: {
        method: 'DELETE',
        path: `/api/jobs/${job.id}`,
        success: 'deleted',
      },
    }[action]

    setActionLoading(true)
    setDetailsError('')
    setSuccessMessage('')

    try {
      const response = await fetch(config.path, {
        method: config.method,
      })

      if (!response.ok) {
        throw new Error(await readApiError(response))
      }

      setSuccessMessage(
        action === 'delete'
          ? `Job #${job.id} deleted successfully.`
          : `Job #${job.id} ${config.success} successfully.`,
      )

      setDetailsOpen(false)
      setSelectedJob(null)

      await loadJobs()
    } catch (err) {
      setDetailsError(
        err instanceof Error
          ? err.message
          : 'The requested action could not be completed.',
      )
    } finally {
      setActionLoading(false)
    }
  }

  const hasActiveFilters = Object.values(appliedFilters).some(
    (value) => value.trim() !== '',
  )

  return (
    <div className="dashboard-content jobs-page">
      <section className="page-heading">
        <div>
          <div className="eyebrow">
            <Workflow size={13} />
            JOB MANAGEMENT
          </div>

          <h1>Jobs</h1>
          <p>Search, filter and manage your registered jobs.</p>
        </div>

        <div className="heading-actions">
          <span className="last-updated">
            {totalElements.toLocaleString('en-IN')} total jobs
            {lastRefreshed && (
              <span className="auto-refresh-label">
                {' '}· Auto-refresh: 5s
              </span>
            )}
          </span>

          <button
            type="button"
            className="create-job-button"
            onClick={openCreateModal}
          >
            <Plus size={16} />
            Create Job
          </button>

          <button
            type="button"
            className="refresh-button"
            onClick={() => void loadJobs()}
            disabled={loading}
          >
            <RefreshCw
              size={15}
              className={loading ? 'spinning' : ''}
            />
            Refresh
          </button>
        </div>
      </section>

      {successMessage && (
        <div className="success-banner">
          <CheckCircle2 size={18} />
          <span>{successMessage}</span>
          <button
            type="button"
            onClick={() => setSuccessMessage('')}
            aria-label="Dismiss success message"
          >
            <X size={15} />
          </button>
        </div>
      )}

      <form className="panel jobs-filter-panel" onSubmit={applyFilters}>
        <div className="jobs-filter-heading">
          <div>
            <SlidersHorizontal size={16} />
            <strong>Filters</strong>
          </div>

          <button
            type="button"
            className="clear-filter-button"
            onClick={clearFilters}
          >
            <X size={14} />
            Clear filters
          </button>
        </div>

        <div className="jobs-filter-grid">
          <label className="jobs-search-field">
            <span>Search jobs</span>
            <div className="jobs-input-wrapper">
              <Search size={16} />
              <input
                value={filters.search}
                onChange={(event) =>
                  updateFilter('search', event.target.value)
                }
                placeholder="Search by job name..."
              />
            </div>
          </label>

          <label>
            <span>Tag</span>
            <input
              type="text"
              value={filters.tag}
              onChange={(event) =>
                updateFilter('tag', event.target.value)
              }
              placeholder="Filter by tag..."
            />
          </label>

          <label>
            <span>Status</span>
            <select
              value={filters.status}
              onChange={(event) =>
                updateFilter('status', event.target.value)
              }
            >
              <option value="">All statuses</option>
              {[
                'PENDING',
                'RUNNING',
                'COMPLETED',
                'FAILED',
                'CANCELLED',
                'PAUSED',
              ].map((value) => (
                <option key={value} value={value}>
                  {value}
                </option>
              ))}
            </select>
          </label>

          <label>
            <span>Priority</span>
            <select
              value={filters.priority}
              onChange={(event) =>
                updateFilter('priority', event.target.value)
              }
            >
              <option value="">All priorities</option>
              {['HIGH', 'MEDIUM', 'LOW'].map((value) => (
                <option key={value} value={value}>
                  {value}
                </option>
              ))}
            </select>
          </label>

          <label>
            <span>Job type</span>
            <select
              value={filters.type}
              onChange={(event) =>
                updateFilter('type', event.target.value)
              }
            >
              <option value="">All types</option>
              {['EMAIL', 'SMS', 'REPORT', 'BACKUP'].map((value) => (
                <option key={value} value={value}>
                  {value}
                </option>
              ))}
            </select>
          </label>

          <label>
            <span>Schedule</span>
            <select
              value={filters.scheduleType}
              onChange={(event) =>
                updateFilter('scheduleType', event.target.value)
              }
            >
              <option value="">All schedules</option>
              {['ONE_TIME', 'DAILY', 'HOURLY', 'CRON'].map((value) => (
                <option key={value} value={value}>
                  {value}
                </option>
              ))}
            </select>
          </label>
        </div>

        <div className="jobs-filter-actions">
          <label className="sort-control">
            <span>Sort by</span>
            <select
              value={sortBy}
              onChange={(event) => {
                setSortBy(event.target.value)
                setPage(0)
              }}
            >
              <option value="id">Job ID</option>
              <option value="name">Name</option>
            </select>
          </label>

          <label className="sort-control">
            <span>Direction</span>
            <select
              value={direction}
              onChange={(event) => {
                setDirection(event.target.value)
                setPage(0)
              }}
            >
              <option value="desc">Descending</option>
              <option value="asc">Ascending</option>
            </select>
          </label>

          <button type="submit" className="refresh-button">
            <Search size={15} />
            Apply filters
          </button>
        </div>

        {hasActiveFilters && (
          <div className="active-filter-note">
            Filters are applied. Change the selections and click Apply filters
            to update the results.
          </div>
        )}
      </form>

      {error && (
        <div className="error-banner">
          <AlertCircle size={18} />
          <div>
            <strong>Unable to load jobs</strong>
            <span>{error}</span>
          </div>
          <button type="button" onClick={() => void loadJobs()}>
            Try again
          </button>
        </div>
      )}

      <section className="panel jobs-panel jobs-full-panel">
        <div className="panel-heading jobs-heading">
          <div>
            <h2>All jobs</h2>
            <p>Jobs registered in your Chronix workspace</p>
          </div>

          <span className="record-count">
            {loading ? 'Loading...' : `${jobs.length} displayed`}
          </span>
        </div>

        <div className="table-scroll">
          <table className="jobs-table">
            <thead>
              <tr>
                <th>JOB NAME</th>
                <th>JOB ID</th>
                <th>TYPE</th>
                <th>SCHEDULE</th>
                <th>PRIORITY</th>
                <th>STATUS</th>
                <th>TAGS</th>
                <th>ACTIONS</th>
              </tr>
            </thead>

            <tbody>
              {loading ? (
                <tr>
                  <td colSpan={8} className="table-message">
                    Loading jobs...
                  </td>
                </tr>
              ) : jobs.length === 0 ? (
                <tr>
                  <td colSpan={8} className="table-message">
                    {error
                      ? 'Jobs could not be loaded.'
                      : 'No jobs found. Try changing your filters.'}
                  </td>
                </tr>
              ) : (
                jobs.map((job) => (
                  <tr key={job.id}>
                    <td>
                      <div className="job-name-cell">
                        <div className="job-type-icon">
                          <Workflow size={16} />
                        </div>
                        <strong title={job.name}>{job.name}</strong>
                      </div>
                    </td>

                    <td>
                      <span className="job-id">#{job.id}</span>
                    </td>

                    <td>
                      <span className="type-label">
                        {job.type ?? '—'}
                      </span>
                    </td>

                    <td>
                      <span className="type-label">
                        {job.scheduleType ?? '—'}
                      </span>
                    </td>

                    <td>
                      <PriorityBadge priority={job.priority} />
                    </td>

                    <td>
                      <StatusBadge status={job.status} />
                    </td>

                    <td>
                      <span className="type-label">
                        {job.tags || '—'}
                      </span>
                    </td>

                    <td>
                      <button
                        type="button"
                        className="job-action-button"
                        onClick={() => void openJobDetails(job.id)}
                        title="View job details"
                        aria-label={`View job ${job.id}`}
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

        <div className="jobs-pagination">
          <span>
            Showing{' '}
            {totalElements === 0 ? 0 : page * size + 1}
            {'–'}
            {Math.min((page + 1) * size, totalElements)}
            {' '}of {totalElements.toLocaleString('en-IN')} jobs
          </span>

          <div>
            <button
              type="button"
              className="pagination-button"
              disabled={page === 0 || loading}
              onClick={() =>
                setPage((current) => Math.max(0, current - 1))
              }
              aria-label="Previous page"
            >
              <ChevronLeft size={16} />
            </button>

            <span className="pagination-page">
              Page {totalPages === 0 ? 0 : page + 1} of {totalPages}
            </span>

            <button
              type="button"
              className="pagination-button"
              disabled={page + 1 >= totalPages || loading}
              onClick={() => setPage((current) => current + 1)}
              aria-label="Next page"
            >
              <ChevronRight size={16} />
            </button>
          </div>
        </div>
      </section>

      {createModalOpen && (
        <div
          className="modal-overlay"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) {
              closeCreateModal()
            }
          }}
        >
          <section
            className="create-job-modal"
            role="dialog"
            aria-modal="true"
            aria-labelledby="create-job-title"
          >
            <div className="create-modal-header">
              <div className="create-modal-title">
                <div className="create-modal-icon">
                  <CalendarClock size={20} />
                </div>

                <div>
                  <h2 id="create-job-title">
                    {editingJobId ? 'Edit job' : 'Create new job'}
                  </h2>
                  <p>
                    {editingJobId
                      ? `Update configuration for job #${editingJobId}.`
                      : 'Configure and schedule a new Chronix job.'}
                  </p>
                </div>
              </div>

              <button
                type="button"
                className="modal-close-button"
                onClick={closeCreateModal}
                disabled={creating}
                aria-label="Close modal"
              >
                <X size={19} />
              </button>
            </div>

            <form className="create-job-form" onSubmit={submitJob}>
              <div className="form-section-heading">
                <span>GENERAL INFORMATION</span>
              </div>

              <label className="form-field full-width">
                <span>Job name <b>*</b></span>
                <input
                  type="text"
                  value={form.name}
                  onChange={(event) =>
                    updateForm('name', event.target.value)
                  }
                  placeholder="e.g. Daily Sales Report"
                  maxLength={150}
                  required
                />
              </label>

              <div className="form-grid">
                <label className="form-field">
                  <span>Job type <b>*</b></span>
                  <select
                    value={form.type}
                    onChange={(event) =>
                      updateForm('type', event.target.value as JobType)
                    }
                    required
                  >
                    <option value="EMAIL">EMAIL</option>
                    <option value="SMS">SMS</option>
                    <option value="REPORT">REPORT</option>
                    <option value="BACKUP">BACKUP</option>
                  </select>
                </label>

                <label className="form-field">
                  <span>Priority <b>*</b></span>
                  <select
                    value={form.priority}
                    onChange={(event) =>
                      updateForm(
                        'priority',
                        event.target.value as JobPriority,
                      )
                    }
                    required
                  >
                    <option value="HIGH">HIGH</option>
                    <option value="MEDIUM">MEDIUM</option>
                    <option value="LOW">LOW</option>
                  </select>
                </label>
              </div>

              <label className="form-field full-width">
                <span>Payload <b>*</b></span>
                <textarea
                  value={form.payload}
                  onChange={(event) =>
                    updateForm('payload', event.target.value)
                  }
                  placeholder="Enter the job payload..."
                  rows={4}
                  required
                />
                <small>
                  Data or instructions that will be passed to the job executor.
                </small>
              </label>

              <div className="form-section-heading">
                <span>SCHEDULING</span>
              </div>

              <div className="form-grid">
                <label className="form-field">
                  <span>Schedule type <b>*</b></span>
                  <select
                    value={form.scheduleType}
                    onChange={(event) =>
                      updateForm(
                        'scheduleType',
                        event.target.value as ScheduleType,
                      )
                    }
                    required
                  >
                    <option value="ONE_TIME">ONE_TIME</option>
                    <option value="DAILY">DAILY</option>
                    <option value="HOURLY">HOURLY</option>
                    <option value="CRON">CRON</option>
                  </select>
                </label>

                <label className="form-field">
                  <span>Scheduled at <b>*</b></span>
                  <input
                    type="datetime-local"
                    value={form.scheduledAt}
                    min={editingJobId ? toDateTimeInput(new Date().toISOString()) : getDefaultScheduledAt()}
                    onChange={(event) =>
                      updateForm('scheduledAt', event.target.value)
                    }
                    required
                  />
                </label>
              </div>

              {form.scheduleType === 'CRON' && (
                <label className="form-field full-width">
                  <span>Cron expression <b>*</b></span>
                  <input
                    type="text"
                    value={form.cronExpression}
                    onChange={(event) =>
                      updateForm('cronExpression', event.target.value)
                    }
                    placeholder="e.g. 0 0 9 * * *"
                    required
                  />
                  <small>
                    Enter a cron expression supported by your Chronix scheduler.
                  </small>
                </label>
              )}

              <div className="form-section-heading">
                <span>ADVANCED CONFIGURATION</span>
                <small>All fields in this section are optional.</small>
              </div>

              <div className="form-grid">
                <label className="form-field">
                  <span>Dependency job ID</span>
                  <input
                    type="number"
                    min="1"
                    step="1"
                    value={form.dependsOnJobId}
                    onChange={(event) =>
                      updateForm('dependsOnJobId', event.target.value)
                    }
                    placeholder="e.g. 120"
                  />
                </label>

                <label className="form-field">
                  <span>Tags</span>
                  <input
                    type="text"
                    value={form.tags}
                    onChange={(event) =>
                      updateForm('tags', event.target.value)
                    }
                    placeholder="reports, daily"
                  />
                </label>

                <label className="form-field">
                  <span>Rate limit</span>
                  <input
                    type="number"
                    min="1"
                    step="1"
                    value={form.rateLimit}
                    onChange={(event) =>
                      updateForm('rateLimit', event.target.value)
                    }
                    placeholder="e.g. 10"
                  />
                </label>

                <label className="form-field">
                  <span>Rate limit window (seconds)</span>
                  <input
                    type="number"
                    min="1"
                    step="1"
                    value={form.rateLimitWindowSeconds}
                    onChange={(event) =>
                      updateForm(
                        'rateLimitWindowSeconds',
                        event.target.value,
                      )
                    }
                    placeholder="e.g. 60"
                  />
                </label>

                <label className="form-field full-width">
                  <span>Maximum concurrent executions</span>
                  <input
                    type="number"
                    min="1"
                    step="1"
                    value={form.maxConcurrentExecutions}
                    onChange={(event) =>
                      updateForm(
                        'maxConcurrentExecutions',
                        event.target.value,
                      )
                    }
                    placeholder="1"
                  />
                </label>
              </div>

              {createError && (
                <div className="create-form-error">
                  <AlertCircle size={16} />
                  <span>{createError}</span>
                </div>
              )}

              <div className="create-modal-footer">
                <button
                  type="button"
                  className="modal-cancel-button"
                  onClick={closeCreateModal}
                  disabled={creating}
                >
                  Cancel
                </button>

                <button
                  type="submit"
                  className="create-job-button"
                  disabled={creating}
                >
                  {creating ? (
                    <>
                      <RefreshCw size={15} className="spinning" />
                      {editingJobId ? 'Saving...' : 'Creating...'}
                    </>
                  ) : (
                    <>
                      {editingJobId ? (
                        <CheckCircle2 size={16} />
                      ) : (
                        <Plus size={16} />
                      )}
                      {editingJobId ? 'Save Changes' : 'Create Job'}
                    </>
                  )}
                </button>
              </div>
            </form>
          </section>
        </div>
      )}

      {detailsOpen && (
        <div
          className="modal-overlay"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) {
              closeDetails()
            }
          }}
        >
          <section
            className="create-job-modal job-details-modal"
            role="dialog"
            aria-modal="true"
            aria-labelledby="job-details-title"
          >
            <div className="create-modal-header">
              <div className="create-modal-title">
                <div className="create-modal-icon">
                  <Workflow size={20} />
                </div>

                <div>
                  <h2 id="job-details-title">Job details</h2>
                  <p>
                    {selectedJob
                      ? `Job #${selectedJob.id} · ${selectedJob.name}`
                      : 'Loading job information...'}
                  </p>
                </div>
              </div>

              <button
                type="button"
                className="modal-close-button"
                onClick={closeDetails}
                disabled={actionLoading}
                aria-label="Close details"
              >
                <X size={19} />
              </button>
            </div>

            <div className="job-details-content">
              {detailsLoading && (
                <div className="job-details-loading">
                  <RefreshCw size={20} className="spinning" />
                  Loading job details...
                </div>
              )}

              {detailsError && (
                <div className="create-form-error">
                  <AlertCircle size={16} />
                  <span>{detailsError}</span>
                </div>
              )}

              {selectedJob && (
                <>
                  <div className="job-details-summary">
                    <div>
                      <span className="details-label">JOB ID</span>
                      <strong>#{selectedJob.id}</strong>
                    </div>

                    <div>
                      <span className="details-label">STATUS</span>
                      <StatusBadge status={selectedJob.status} />
                    </div>

                    <div>
                      <span className="details-label">PRIORITY</span>
                      <PriorityBadge priority={selectedJob.priority} />
                    </div>
                  </div>

                  <div className="job-details-grid">
                    <div className="job-detail-item">
                      <span>Job name</span>
                      <strong>{selectedJob.name}</strong>
                    </div>

                    <div className="job-detail-item">
                      <span>Job type</span>
                      <strong>{selectedJob.type || '—'}</strong>
                    </div>

                    <div className="job-detail-item">
                      <span>Schedule type</span>
                      <strong>{selectedJob.scheduleType || '—'}</strong>
                    </div>

                    <div className="job-detail-item">
                      <span>Scheduled at</span>
                      <strong>{formatDate(selectedJob.scheduledAt)}</strong>
                    </div>

                    <div className="job-detail-item">
                      <span>Cron expression</span>
                      <strong>{selectedJob.cronExpression || '—'}</strong>
                    </div>

                    <div className="job-detail-item">
                      <span>Dependency job ID</span>
                      <strong>
                        {selectedJob.dependsOnJobId
                          ? `#${selectedJob.dependsOnJobId}`
                          : 'None'}
                      </strong>
                    </div>

                    <div className="job-detail-item">
                      <span>Tags</span>
                      <strong>{selectedJob.tags || '—'}</strong>
                    </div>

                    <div className="job-detail-item">
                      <span>Rate limit</span>
                      <strong>
                        {selectedJob.rateLimit != null
                          ? `${selectedJob.rateLimit} executions`
                          : 'Not configured'}
                      </strong>
                    </div>

                    <div className="job-detail-item">
                      <span>Rate limit window</span>
                      <strong>
                        {selectedJob.rateLimitWindowSeconds != null
                          ? `${selectedJob.rateLimitWindowSeconds} seconds`
                          : '—'}
                      </strong>
                    </div>

                    <div className="job-detail-item">
                      <span>Max concurrent executions</span>
                      <strong>
                        {selectedJob.maxConcurrentExecutions ?? '—'}
                      </strong>
                    </div>
                  </div>

                  <div className="job-payload-section">
                    <span className="details-label">JOB PAYLOAD</span>
                    <pre>{selectedJob.payload || 'No payload available.'}</pre>
                  </div>

                  <div className="job-details-actions">
                    {canEdit(selectedJob) && (
                      <button
                        type="button"
                        className="job-modal-action edit"
                        onClick={() => startEditing(selectedJob)}
                        disabled={actionLoading}
                      >
                        <Pencil size={15} />
                        Edit
                      </button>
                    )}

                    {selectedJob.status === 'PENDING' && (
                      <>
                        <button
                          type="button"
                          className="job-modal-action pause"
                          onClick={() =>
                            void performJobAction('pause', selectedJob)
                          }
                          disabled={actionLoading}
                        >
                          <Pause size={15} />
                          Pause
                        </button>

                        <button
                          type="button"
                          className="job-modal-action cancel"
                          onClick={() =>
                            void performJobAction('cancel', selectedJob)
                          }
                          disabled={actionLoading}
                        >
                          <Ban size={15} />
                          Cancel
                        </button>
                      </>
                    )}

                    {selectedJob.status === 'PAUSED' && (
                      <button
                        type="button"
                        className="job-modal-action resume"
                        onClick={() =>
                          void performJobAction('resume', selectedJob)
                        }
                        disabled={actionLoading}
                      >
                        <Play size={15} />
                        Resume
                      </button>
                    )}

                    {selectedJob.status === 'FAILED' && (
                      <button
                        type="button"
                        className="job-modal-action retry"
                        onClick={() =>
                          void performJobAction('retry', selectedJob)
                        }
                        disabled={actionLoading}
                      >
                        <RotateCcw size={15} />
                        Retry
                      </button>
                    )}

                    {selectedJob.status !== 'RUNNING' && (
                      <button
                        type="button"
                        className="job-modal-action delete"
                        onClick={() =>
                          void performJobAction('delete', selectedJob)
                        }
                        disabled={actionLoading}
                      >
                        <Trash2 size={15} />
                        Delete
                      </button>
                    )}

                    {actionLoading && (
                      <span className="job-action-progress">
                        <RefreshCw size={14} className="spinning" />
                        Processing...
                      </span>
                    )}
                  </div>

                  <p className="job-action-hint">
                    Available actions depend on the current job status.
                    Running jobs cannot be deleted.
                  </p>
                </>
              )}
            </div>
          </section>
        </div>
      )}
    </div>
  )
}
