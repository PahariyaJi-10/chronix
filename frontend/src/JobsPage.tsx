
import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type FormEvent,
} from 'react'
import {
  AlertCircle,
  CalendarClock,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Plus,
  RefreshCw,
  Search,
  SlidersHorizontal,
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

  // Prevent overlapping background refresh requests.
  const refreshingRef = useRef(false)

  const [createModalOpen, setCreateModalOpen] = useState(false)
  const [form, setForm] = useState<JobForm>(createInitialForm)
  const [creating, setCreating] = useState(false)
  const [createError, setCreateError] = useState('')
  const [successMessage, setSuccessMessage] = useState('')

  const loadJobs = useCallback(
    async (signal?: AbortSignal, silent = false) => {
      if (silent && refreshingRef.current) {
        return
      }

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

        // Background refresh failures should not clear the existing table.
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

  // Initial load and reload when filters, sorting or page changes.
  useEffect(() => {
    const controller = new AbortController()

    void loadJobs(controller.signal)

    return () => controller.abort()
  }, [loadJobs])

  // Automatically refresh job data every 5 seconds.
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
    setForm(createInitialForm())
    setCreateError('')
    setSuccessMessage('')
    setCreateModalOpen(true)
  }

  function closeCreateModal() {
    if (creating) return

    setCreateModalOpen(false)
    setCreateError('')
  }

  async function createJob(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setCreateError('')
    setSuccessMessage('')

    if (form.scheduleType === 'CRON' && !form.cronExpression.trim()) {
      setCreateError('Please enter a cron expression.')
      return
    }

    if (
      form.scheduledAt &&
      new Date(form.scheduledAt).getTime() < Date.now()
    ) {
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
      Boolean(form.rateLimit) !== Boolean(form.rateLimitWindowSeconds)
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
      const response = await fetch('/api/jobs', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
        },
        body: JSON.stringify(payload),
      })

      const result = await response.json().catch(() => null)

      if (!response.ok) {
        const message =
          result?.message ||
          result?.detail ||
          result?.error ||
          `Unable to create job (HTTP ${response.status}).`

        throw new Error(
          typeof message === 'string'
            ? message
            : 'Please check the submitted job details.',
        )
      }

      setCreateModalOpen(false)
      setForm(createInitialForm())
      setCreateError('')
      setSuccessMessage('Job created successfully.')

      setPage(0)

      if (page === 0) {
        void loadJobs()
      }
    } catch (err) {
      setCreateError(
        err instanceof Error
          ? err.message
          : 'Something went wrong while creating the job.',
      )
    } finally {
      setCreating(false)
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

          <button
            type="button"
            onClick={() => void loadJobs()}
          >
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
              </tr>
            </thead>

            <tbody>
              {loading ? (
                <tr>
                  <td colSpan={7} className="table-message">
                    Loading jobs...
                  </td>
                </tr>
              ) : jobs.length === 0 ? (
                <tr>
                  <td colSpan={7} className="table-message">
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

                        <strong title={job.name}>
                          {job.name}
                        </strong>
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
                  <h2 id="create-job-title">Create new job</h2>
                  <p>Configure and schedule a new Chronix job.</p>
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

            <form className="create-job-form" onSubmit={createJob}>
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
                    min={getDefaultScheduledAt()}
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
                      Creating...
                    </>
                  ) : (
                    <>
                      <Plus size={16} />
                      Create Job
                    </>
                  )}
                </button>
              </div>
            </form>
          </section>
        </div>
      )}
    </div>
  )
}
