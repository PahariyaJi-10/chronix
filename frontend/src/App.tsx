
import { useCallback, useEffect, useState } from 'react'
import {
  Activity,
  AlertCircle,
  ArrowDownRight,
  ArrowUpRight,
  Bell,
  CheckCircle2,
  ChevronDown,
  CircleHelp,
  Clock3,
  Command,
  FileText,
  Gauge,
  GitBranch,
  LayoutDashboard,
  ListTodo,
  RefreshCw,
  Search,
  Settings,
  ShieldCheck,
  Workflow,
  XCircle,
  Zap,
} from 'lucide-react'
import {
  Bar,
  BarChart,
  CartesianGrid,
  Cell,
  Pie,
  PieChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'

import JobsPage from './JobsPage'
import ExecutionsPage from './ExecutionsPage'
import RunsPage from './RunsPage'
import DLQPage from './DLQPage'
import AuditLogsPage from './AuditLogsPage'
import SystemHealthPage from './SystemHealthPage'
import SettingsPage from './SettingsPage'
import './App.css'

type JobStatus =
  | 'PENDING'
  | 'RUNNING'
  | 'COMPLETED'
  | 'FAILED'
  | 'CANCELLED'
  | 'PAUSED'

type ActivePage =
  | 'overview'
  | 'jobs'
  | 'executions'
  | 'runs'
  | 'dlq'
  | 'audit'
  | 'system-health'
  | 'settings'

interface Job {
  id: number
  name: string
  type: string | null
  status: JobStatus
  priority: string | null
  scheduleType: string | null
}

interface JobsResponse {
  content: Job[]
  totalElements: number
  totalPages: number
  number: number
  size: number
}

interface JobMetrics {
  totalJobs: number
  pendingJobs: number
  runningJobs: number
  completedJobs: number
  failedJobs: number
  cancelledJobs: number
  pausedJobs: number
}

interface ExecutionMetrics {
  totalExecutions: number
  successfulExecutions: number
  failedExecutions: number
  runningExecutions: number
  successRate: number
  failureRate: number
  averageExecutionTimeMs: number
  totalExecutionTimeMs: number
}

interface JobRunMetrics {
  totalRuns: number
  pendingRuns: number
  runningRuns: number
  completedRuns: number
  failedRuns: number
  cancelledRuns: number
  successRate: number
  failureRate: number
}

const emptyJobMetrics: JobMetrics = {
  totalJobs: 0,
  pendingJobs: 0,
  runningJobs: 0,
  completedJobs: 0,
  failedJobs: 0,
  cancelledJobs: 0,
  pausedJobs: 0,
}

const emptyExecutionMetrics: ExecutionMetrics = {
  totalExecutions: 0,
  successfulExecutions: 0,
  failedExecutions: 0,
  runningExecutions: 0,
  successRate: 0,
  failureRate: 0,
  averageExecutionTimeMs: 0,
  totalExecutionTimeMs: 0,
}

const emptyJobRunMetrics: JobRunMetrics = {
  totalRuns: 0,
  pendingRuns: 0,
  runningRuns: 0,
  completedRuns: 0,
  failedRuns: 0,
  cancelledRuns: 0,
  successRate: 0,
  failureRate: 0,
}

const statusColors: Record<string, string> = {
  COMPLETED: '#22c55e',
  FAILED: '#ef4444',
  RUNNING: '#38bdf8',
  PENDING: '#f59e0b',
  CANCELLED: '#64748b',
  PAUSED: '#a78bfa',
}

function formatNumber(value: number) {
  return new Intl.NumberFormat('en-IN').format(value)
}

function formatDuration(milliseconds: number) {
  if (!Number.isFinite(milliseconds) || milliseconds <= 0) return '0 ms'
  if (milliseconds < 1000) return `${Math.round(milliseconds)} ms`
  return `${(milliseconds / 1000).toFixed(2)} s`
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

function App() {
  const [activePage, setActivePage] = useState<ActivePage>('overview')

  const [jobRunMetrics, setJobRunMetrics] =
    useState<JobRunMetrics>(emptyJobRunMetrics)
  const [jobs, setJobs] = useState<Job[]>([])
  const [jobMetrics, setJobMetrics] = useState<JobMetrics>(emptyJobMetrics)
  const [executionMetrics, setExecutionMetrics] =
    useState<ExecutionMetrics>(emptyExecutionMetrics)

  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [error, setError] = useState('')

  const loadDashboard = useCallback(async (isRefresh = false) => {
    if (isRefresh) setRefreshing(true)
    else setLoading(true)

    setError('')

    try {
      const [
        jobsResponse,
        jobsMetricsResponse,
        executionsResponse,
        runsResponse,
      ] = await Promise.all([
        fetch('/api/jobs?size=8&sortBy=id&direction=desc'),
        fetch('/api/metrics'),
        fetch('/api/executions/metrics'),
        fetch('/api/runs/metrics'),
      ])

      if (!jobsResponse.ok) {
        throw new Error(`Jobs API returned HTTP ${jobsResponse.status}`)
      }

      if (!jobsMetricsResponse.ok) {
        throw new Error(
          `Job metrics API returned HTTP ${jobsMetricsResponse.status}`,
        )
      }

      if (!executionsResponse.ok) {
        throw new Error(
          `Execution metrics API returned HTTP ${executionsResponse.status}`,
        )
      }

      if (!runsResponse.ok) {
        throw new Error(
          `Run metrics API returned HTTP ${runsResponse.status}`,
        )
      }

      const [
        jobsData,
        jobMetricsData,
        executionData,
        runsData,
      ] = await Promise.all([
        jobsResponse.json() as Promise<JobsResponse>,
        jobsMetricsResponse.json() as Promise<JobMetrics>,
        executionsResponse.json() as Promise<ExecutionMetrics>,
        runsResponse.json() as Promise<JobRunMetrics>,
      ])

      setJobs(jobsData.content ?? [])
      setJobMetrics(jobMetricsData)
      setExecutionMetrics(executionData)
      setJobRunMetrics(runsData)
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : 'Unable to load dashboard data.',
      )
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  useEffect(() => {
    void loadDashboard()
  }, [loadDashboard])

  const jobStatusData = [
    {
      name: 'Completed',
      value: jobMetrics.completedJobs,
      color: statusColors.COMPLETED,
    },
    {
      name: 'Failed',
      value: jobMetrics.failedJobs,
      color: statusColors.FAILED,
    },
    {
      name: 'Running',
      value: jobMetrics.runningJobs,
      color: statusColors.RUNNING,
    },
    {
      name: 'Pending',
      value: jobMetrics.pendingJobs,
      color: statusColors.PENDING,
    },
    {
      name: 'Paused',
      value: jobMetrics.pausedJobs,
      color: statusColors.PAUSED,
    },
    {
      name: 'Cancelled',
      value: jobMetrics.cancelledJobs,
      color: statusColors.CANCELLED,
    },
  ].filter((item) => item.value > 0)

  const executionData = [
    {
      name: 'Successful',
      executions: executionMetrics.successfulExecutions,
      fill: '#22c55e',
    },
    {
      name: 'Failed',
      executions: executionMetrics.failedExecutions,
      fill: '#ef4444',
    },
    {
      name: 'Running',
      executions: executionMetrics.runningExecutions,
      fill: '#38bdf8',
    },
  ]

  const successRate = Number(executionMetrics.successRate || 0)
  const failureRate = Number(executionMetrics.failureRate || 0)

  const pageTitle: Record<ActivePage, string> = {
    overview: 'Overview',
    jobs: 'Jobs',
    executions: 'Executions',
    runs: 'Runs',
    dlq: 'Dead Letter Queue',
    audit: 'Audit Logs',
    'system-health': 'System Health',
    settings: 'Settings',
  }

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <div className="brand-icon">
            <Workflow size={23} strokeWidth={2.3} />
          </div>

          <div className="brand-copy">
            <span className="brand-name">chronix</span>
            <span className="brand-subtitle">
              DISTRIBUTED SCHEDULER
            </span>
          </div>
        </div>

        <div className="workspace-switcher">
          <div className="workspace-avatar">C</div>

          <div className="workspace-info">
            <strong>Chronix Workspace</strong>
            <span>Personal workspace</span>
          </div>

          <ChevronDown size={15} />
        </div>

        <div className="nav-section">
          <span className="nav-heading">WORKSPACE</span>

          <button
            type="button"
            className={`nav-link ${activePage === 'overview' ? 'active' : ''}`}
            onClick={() => setActivePage('overview')}
          >
            <LayoutDashboard size={18} />
            <span>Overview</span>
          </button>

          <button
            type="button"
            className={`nav-link ${activePage === 'jobs' ? 'active' : ''}`}
            onClick={() => setActivePage('jobs')}
          >
            <ListTodo size={18} />
            <span>Jobs</span>
            <span className="nav-count">{jobMetrics.totalJobs}</span>
          </button>

          <button
            type="button"
            className={`nav-link ${activePage === 'executions' ? 'active' : ''}`}
            onClick={() => setActivePage('executions')}
          >
            <Activity size={18} />
            <span>Executions</span>
            <span className="nav-count">
              {executionMetrics.totalExecutions}
            </span>
          </button>

          <button
            type="button"
            className={`nav-link ${activePage === 'runs' ? 'active' : ''}`}
            onClick={() => setActivePage('runs')}
          >
            <GitBranch size={18} />
            <span>Runs</span>
            <span className="nav-count">{jobRunMetrics.totalRuns}</span>
          </button>

          <button
            type="button"
            className={`nav-link ${activePage === 'dlq' ? 'active' : ''}`}
            onClick={() => setActivePage('dlq')}
          >
            <AlertCircle size={18} />
            <span>Dead Letter Queue</span>
          </button>

          <button
            type="button"
            className={`nav-link ${activePage === 'audit' ? 'active' : ''}`}
            onClick={() => setActivePage('audit')}
          >
            <FileText size={18} />
            <span>Audit Logs</span>
          </button>
        </div>

        <div className="nav-section">
          <span className="nav-heading">INFRASTRUCTURE</span>

          <button
            type="button"
            className={`nav-link ${activePage === 'system-health' ? 'active' : ''}`}
            onClick={() => setActivePage('system-health')}
          >
            <Gauge size={18} />
            <span>System Health</span>
          </button>

          <a
            className="nav-link"
            href="http://localhost:3000"
            target="_blank"
            rel="noreferrer"
          >
            <Activity size={18} />
            <span>Grafana</span>
            <ArrowUpRight size={13} className="external-icon" />
          </a>
        </div>

        <div className="sidebar-spacer" />

        <div className="sidebar-status">
          <span className="online-indicator" />

          <div>
            <strong>System operational</strong>
            <span>Connected to Chronix API</span>
          </div>

          <ShieldCheck size={17} />
        </div>

        <div className="sidebar-footer">
          <button
            type="button"
            className={`nav-link ${activePage === 'settings' ? 'active' : ''}`}
            onClick={() => setActivePage('settings')}
          >
            <Settings size={18} />
            <span>Settings</span>
          </button>

          <a className="nav-link" href="#help">
            <CircleHelp size={18} />
            <span>Help &amp; support</span>
          </a>

          <div className="user-profile">
            <div className="user-avatar">D</div>

            <div className="user-info">
              <strong>Chronix Admin</strong>
              <span>Administrator</span>
            </div>

            <ChevronDown size={15} />
          </div>
        </div>
      </aside>

      <main className="main-content">
        <header className="topbar">
          <div className="breadcrumbs">
            <span>Workspace</span>
            <span className="breadcrumb-separator">/</span>
            <strong>{pageTitle[activePage]}</strong>
          </div>

          <div className="topbar-actions">
            <div className="environment-badge">
              <span className="online-indicator" />
              Development
            </div>

            <button className="icon-button" aria-label="Search">
              <Search size={18} />
            </button>

            <button className="icon-button" aria-label="Notifications">
              <Bell size={18} />
              <span className="notification-dot" />
            </button>

            <div className="topbar-divider" />
            <div className="topbar-avatar">D</div>
          </div>
        </header>

        {activePage === 'overview' ? (
          <div className="dashboard-content">
            <section className="page-heading">
              <div>
                <div className="eyebrow">
                  <Zap size={13} />
                  COMMAND CENTER
                </div>

                <h1>Overview</h1>
                <p>
                  Monitor your distributed jobs and execution performance.
                </p>
              </div>

              <div className="heading-actions">
                <span className="last-updated">
                  <Clock3 size={14} />
                  Live backend data
                </span>

                <button
                  className="refresh-button"
                  onClick={() => void loadDashboard(true)}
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
                  <strong>Unable to refresh dashboard</strong>
                  <span>{error}</span>
                </div>

                <button onClick={() => void loadDashboard(true)}>
                  Try again
                </button>
              </div>
            )}

            <section className="metrics-grid">
              <article className="metric-card">
                <div className="metric-top">
                  <span className="metric-label">Total jobs</span>
                  <div className="metric-icon purple">
                    <ListTodo size={19} />
                  </div>
                </div>

                <div className="metric-value">
                  {loading ? '—' : formatNumber(jobMetrics.totalJobs)}
                </div>

                <div className="metric-foot">
                  <span className="metric-neutral">
                    All registered jobs
                  </span>
                </div>
              </article>

              <article className="metric-card">
                <div className="metric-top">
                  <span className="metric-label">Completed jobs</span>
                  <div className="metric-icon green">
                    <CheckCircle2 size={19} />
                  </div>
                </div>

                <div className="metric-value">
                  {loading ? '—' : formatNumber(jobMetrics.completedJobs)}
                </div>

                <div className="metric-foot">
                  <span className="metric-positive">
                    <ArrowUpRight size={14} />
                    {jobMetrics.totalJobs
                      ? `${(
                          (jobMetrics.completedJobs / jobMetrics.totalJobs) *
                          100
                        ).toFixed(1)}%`
                      : '0%'}
                  </span>

                  <span className="metric-neutral">of all jobs</span>
                </div>
              </article>

              <article className="metric-card">
                <div className="metric-top">
                  <span className="metric-label">Failed jobs</span>
                  <div className="metric-icon red">
                    <XCircle size={19} />
                  </div>
                </div>

                <div className="metric-value">
                  {loading ? '—' : formatNumber(jobMetrics.failedJobs)}
                </div>

                <div className="metric-foot">
                  <span className="metric-negative">
                    <ArrowDownRight size={14} />
                    {jobMetrics.totalJobs
                      ? `${(
                          (jobMetrics.failedJobs / jobMetrics.totalJobs) *
                          100
                        ).toFixed(1)}%`
                      : '0%'}
                  </span>

                  <span className="metric-neutral">of all jobs</span>
                </div>
              </article>

              <article className="metric-card">
                <div className="metric-top">
                  <span className="metric-label">Total executions</span>
                  <div className="metric-icon blue">
                    <Activity size={19} />
                  </div>
                </div>

                <div className="metric-value">
                  {loading
                    ? '—'
                    : formatNumber(executionMetrics.totalExecutions)}
                </div>

                <div className="metric-foot">
                  <span className="metric-neutral">
                    {formatDuration(
                      executionMetrics.averageExecutionTimeMs,
                    )}{' '}
                    average duration
                  </span>
                </div>
              </article>
            </section>

            <section className="charts-grid">
              <article className="panel status-panel">
                <div className="panel-heading">
                  <div>
                    <h2>Job distribution</h2>
                    <p>Breakdown by current job status</p>
                  </div>

                  <span className="panel-menu">
                    <Command size={17} />
                  </span>
                </div>

                <div className="status-chart-area">
                  <div className="donut-chart">
                    <ResponsiveContainer width="100%" height="100%">
                      <PieChart>
                        <Pie
                          data={jobStatusData}
                          dataKey="value"
                          nameKey="name"
                          innerRadius="70%"
                          outerRadius="92%"
                          paddingAngle={3}
                          stroke="none"
                        >
                          {jobStatusData.map((entry) => (
                            <Cell key={entry.name} fill={entry.color} />
                          ))}
                        </Pie>

                        <Tooltip
                          contentStyle={{
                            background: '#151c2b',
                            border: '1px solid #293449',
                            borderRadius: 10,
                            color: '#f1f5f9',
                          }}
                        />
                      </PieChart>
                    </ResponsiveContainer>

                    <div className="donut-center">
                      <strong>
                        {loading ? '—' : jobMetrics.totalJobs}
                      </strong>
                      <span>Total jobs</span>
                    </div>
                  </div>

                  <div className="legend-list">
                    {[
                      {
                        name: 'Completed',
                        value: jobMetrics.completedJobs,
                        color: statusColors.COMPLETED,
                      },
                      {
                        name: 'Failed',
                        value: jobMetrics.failedJobs,
                        color: statusColors.FAILED,
                      },
                      {
                        name: 'Running',
                        value: jobMetrics.runningJobs,
                        color: statusColors.RUNNING,
                      },
                      {
                        name: 'Pending',
                        value: jobMetrics.pendingJobs,
                        color: statusColors.PENDING,
                      },
                      {
                        name: 'Paused',
                        value: jobMetrics.pausedJobs,
                        color: statusColors.PAUSED,
                      },
                      {
                        name: 'Cancelled',
                        value: jobMetrics.cancelledJobs,
                        color: statusColors.CANCELLED,
                      },
                    ].map((item) => (
                      <div className="legend-item" key={item.name}>
                        <span className="legend-label">
                          <span
                            className="legend-dot"
                            style={{ background: item.color }}
                          />
                          {item.name}
                        </span>

                        <strong>{loading ? '—' : item.value}</strong>
                      </div>
                    ))}
                  </div>
                </div>
              </article>

              <article className="panel execution-panel">
                <div className="panel-heading">
                  <div>
                    <h2>Execution attempt outcomes</h2>
                    <p>Individual attempts, including retries</p>
                  </div>

                  <span className="panel-menu">
                    <Activity size={17} />
                  </span>
                </div>

                <div className="execution-summary">
                  <div>
                    <span className="summary-label">Success rate</span>
                    <strong className="success-rate">
                      {loading ? '—' : `${successRate.toFixed(2)}%`}
                    </strong>
                  </div>

                  <div className="failure-summary">
                    <span className="summary-label">Failure rate</span>
                    <strong>
                      {loading ? '—' : `${failureRate.toFixed(2)}%`}
                    </strong>
                  </div>
                </div>

                <div className="execution-chart">
                  <ResponsiveContainer width="100%" height="100%">
                    <BarChart
                      data={executionData}
                      layout="vertical"
                      margin={{
                        top: 8,
                        right: 20,
                        left: 10,
                        bottom: 8,
                      }}
                    >
                      <CartesianGrid
                        stroke="#263246"
                        horizontal={false}
                      />

                      <XAxis
                        type="number"
                        axisLine={false}
                        tickLine={false}
                        tick={{ fill: '#8491a7', fontSize: 11 }}
                        allowDecimals={false}
                      />

                      <YAxis
                        type="category"
                        dataKey="name"
                        axisLine={false}
                        tickLine={false}
                        tick={{ fill: '#aab5c7', fontSize: 12 }}
                        width={85}
                      />

                      <Tooltip
                        cursor={{ fill: '#202b3d' }}
                        contentStyle={{
                          background: '#151c2b',
                          border: '1px solid #293449',
                          borderRadius: 10,
                          color: '#f1f5f9',
                        }}
                      />

                      <Bar
                        dataKey="executions"
                        radius={[0, 5, 5, 0]}
                        barSize={19}
                      >
                        {executionData.map((entry) => (
                          <Cell key={entry.name} fill={entry.fill} />
                        ))}
                      </Bar>
                    </BarChart>
                  </ResponsiveContainer>
                </div>

                <div className="execution-footer">
                  <span>
                    <span
                      className="legend-dot"
                      style={{ background: '#22c55e' }}
                    />
                    {formatNumber(
                      executionMetrics.successfulExecutions,
                    )}{' '}
                    successful
                  </span>

                  <span>
                    <span
                      className="legend-dot"
                      style={{ background: '#ef4444' }}
                    />
                    {formatNumber(executionMetrics.failedExecutions)} failed
                  </span>
                </div>
              </article>

              <article className="panel execution-panel">
                <div className="panel-heading">
                  <div>
                    <h2>Job run outcomes</h2>
                    <p>Final results after all retry attempts</p>
                  </div>

                  <span className="panel-menu">
                    <CheckCircle2 size={17} />
                  </span>
                </div>

                <div className="execution-summary">
                  <div>
                    <span className="summary-label">
                      Run success rate
                    </span>

                    <strong className="success-rate">
                      {loading
                        ? '—'
                        : `${jobRunMetrics.successRate.toFixed(2)}%`}
                    </strong>
                  </div>

                  <div className="failure-summary">
                    <span className="summary-label">
                      Run failure rate
                    </span>

                    <strong>
                      {loading
                        ? '—'
                        : `${jobRunMetrics.failureRate.toFixed(2)}%`}
                    </strong>
                  </div>
                </div>

                <div className="execution-footer">
                  <span>
                    <span
                      className="legend-dot"
                      style={{ background: '#22c55e' }}
                    />
                    {formatNumber(jobRunMetrics.completedRuns)} completed
                  </span>

                  <span>
                    <span
                      className="legend-dot"
                      style={{ background: '#ef4444' }}
                    />
                    {formatNumber(jobRunMetrics.failedRuns)} failed
                  </span>
                </div>

                <div className="execution-footer">
                  <span>
                    Total runs: {formatNumber(jobRunMetrics.totalRuns)}
                  </span>

                  <span>
                    Pending: {formatNumber(jobRunMetrics.pendingRuns)}
                    {' · '}
                    Running: {formatNumber(jobRunMetrics.runningRuns)}
                  </span>
                </div>

                <div className="execution-footer">
                  <span>
                    Cancelled: {formatNumber(jobRunMetrics.cancelledRuns)}
                  </span>
                </div>
              </article>
            </section>

            <section className="panel jobs-panel">
              <div className="panel-heading jobs-heading">
                <div>
                  <h2>Recent jobs</h2>
                  <p>Your latest registered jobs in Chronix</p>
                </div>

                <div className="jobs-heading-actions">
                  <span className="record-count">
                    {loading
                      ? 'Loading...'
                      : `${jobs.length} of ${jobMetrics.totalJobs} jobs`}
                  </span>

                  <button
                    className="text-button"
                    onClick={() => void loadDashboard(true)}
                  >
                    <RefreshCw size={14} />
                    Refresh list
                  </button>
                </div>
              </div>

              <div className="table-scroll">
                <table className="jobs-table">
                  <thead>
                    <tr>
                      <th>JOB NAME</th>
                      <th>JOB ID</th>
                      <th>TYPE</th>
                      <th>PRIORITY</th>
                      <th>STATUS</th>
                    </tr>
                  </thead>

                  <tbody>
                    {loading ? (
                      <tr>
                        <td colSpan={5} className="table-message">
                          Loading jobs...
                        </td>
                      </tr>
                    ) : jobs.length === 0 ? (
                      <tr>
                        <td colSpan={5} className="table-message">
                          No jobs found.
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

                              <strong>{job.name}</strong>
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
                            <PriorityBadge priority={job.priority} />
                          </td>

                          <td>
                            <StatusBadge status={job.status} />
                          </td>
                        </tr>
                      ))
                    )}
                  </tbody>
                </table>
              </div>

              <div className="jobs-heading-actions" style={{ padding: 16 }}>
                <button
                  className="text-button"
                  onClick={() => setActivePage('jobs')}
                >
                  View all jobs
                </button>
              </div>
            </section>

            <footer className="dashboard-footer">
              <span>
                <Command size={13} /> CHRONIX DISTRIBUTED SCHEDULER
              </span>

              <span>Built for reliable job orchestration.</span>
            </footer>
          </div>
        ) : activePage === 'jobs' ? (
          <JobsPage />
        ) : activePage === 'executions' ? (
          <ExecutionsPage />
        ) : activePage === 'runs' ? (
          <RunsPage />
        ) : activePage === 'dlq' ? (
          <DLQPage />
        ) : activePage === 'audit' ? (
          <AuditLogsPage />
        ) : activePage === 'settings' ? (
          <SettingsPage />
        ) : (
          <SystemHealthPage />
        )}
      </main>
    </div>
  )
}

export default App
