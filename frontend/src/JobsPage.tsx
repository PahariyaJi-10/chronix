
import { useCallback, useEffect, useState, type FormEvent } from 'react'
import {
  AlertCircle,
  ChevronLeft,
  ChevronRight,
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

const initialFilters = {
  search: '',
  tag: '',
  status: '',
  priority: '',
  type: '',
  scheduleType: '',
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

  const loadJobs = useCallback(async (signal?: AbortSignal) => {
    setLoading(true)
    setError('')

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
    } catch (err) {
      if (err instanceof Error && err.name === 'AbortError') {
        return
      }

      setError(
        err instanceof Error ? err.message : 'Unable to load jobs.',
      )
      setJobs([])
      setTotalElements(0)
      setTotalPages(0)
    } finally {
      if (!signal?.aborted) {
        setLoading(false)
      }
    }
  }, [page, size, sortBy, direction, appliedFilters])

  useEffect(() => {
    const controller = new AbortController()

    void loadJobs(controller.signal)

    return () => controller.abort()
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
          </span>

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

      {/* Filters */}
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

      {/* Error */}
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

      {/* Jobs table */}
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

        {/* Pagination */}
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
    </div>
  )
}
