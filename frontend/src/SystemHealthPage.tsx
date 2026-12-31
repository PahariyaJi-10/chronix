import { useCallback, useEffect, useState } from 'react'
import {
  Activity,
  AlertCircle,
  CheckCircle2,
  Clock3,
  Cpu,
  Database,
  Gauge,
  RefreshCw,
  Server,
  ShieldCheck,
  XCircle,
} from 'lucide-react'

interface ServiceStatus {
  name: string
  status: 'UP' | 'DOWN'
  detail: string
}

interface ExecutorMetrics {
  corePoolSize: number
  maxPoolSize: number
  queueCapacity: number
  activeThreads: number
  poolSize: number
  queueSize: number
  availableThreads: number
}

interface JvmMetrics {
  heapUsedBytes: number
  heapMaxBytes: number
  cpuUsagePercent: number
}

interface SystemHealth {
  status: 'UP' | 'DEGRADED'
  checkedAt: string
  services: ServiceStatus[]
  executor: ExecutorMetrics
  jvm: JvmMetrics
}

const emptyData: SystemHealth = {
  status: 'DEGRADED',
  checkedAt: '',
  services: [],
  executor: {
    corePoolSize: 0,
    maxPoolSize: 0,
    queueCapacity: 0,
    activeThreads: 0,
    poolSize: 0,
    queueSize: 0,
    availableThreads: 0,
  },
  jvm: {
    heapUsedBytes: 0,
    heapMaxBytes: 0,
    cpuUsagePercent: 0,
  },
}

function formatBytes(bytes: number) {
  if (!Number.isFinite(bytes) || bytes <= 0) return '—'

  const units = ['B', 'KB', 'MB', 'GB']
  let value = bytes
  let unit = 0

  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024
    unit++
  }

  return `${value.toFixed(1)} ${units[unit]}`
}

function ServiceIcon({ name }: { name: string }) {
  if (name.includes('PostgreSQL')) return <Database size={19} />
  if (name.includes('Prometheus')) return <Activity size={19} />
  if (name.includes('Grafana')) return <Gauge size={19} />
  return <Server size={19} />
}

function SystemHealthPage() {
  const [data, setData] = useState<SystemHealth>(emptyData)
  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [error, setError] = useState('')

  const loadHealth = useCallback(async (manual = false) => {
    if (manual) setRefreshing(true)

    try {
      const response = await fetch('/api/system/health')

      if (!response.ok) {
        throw new Error(`System health API returned HTTP ${response.status}`)
      }

      const result = (await response.json()) as SystemHealth
      setData(result)
      setError('')
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : 'Unable to retrieve system health.',
      )
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  useEffect(() => {
    void loadHealth()

    const interval = window.setInterval(() => {
      void loadHealth()
    }, 5000)

    return () => window.clearInterval(interval)
  }, [loadHealth])

  const heapPercent =
    data.jvm.heapMaxBytes > 0
      ? Math.min(
          100,
          (data.jvm.heapUsedBytes / data.jvm.heapMaxBytes) * 100,
        )
      : 0

  const executorPercent =
    data.executor.maxPoolSize > 0
      ? Math.min(
          100,
          (data.executor.activeThreads / data.executor.maxPoolSize) * 100,
        )
      : 0

  const healthyServices = data.services.filter(
    (service) => service.status === 'UP',
  ).length

  return (
    <div className="dashboard-content system-health-page">
      <section className="page-heading">
        <div>
          <div className="eyebrow">
            <ShieldCheck size={13} />
            INFRASTRUCTURE
          </div>

          <h1>System Health</h1>
          <p>
            Monitor application instances, infrastructure services and
            execution resources.
          </p>
        </div>

        <div className="heading-actions">
          <span className="last-updated">
            <Clock3 size={14} />
            Auto-refresh · 5 seconds
          </span>

          <button
            className="refresh-button"
            onClick={() => void loadHealth(true)}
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
            <strong>Unable to retrieve system health</strong>
            <span>{error}</span>
          </div>
          <button onClick={() => void loadHealth(true)}>Try again</button>
        </div>
      )}

      <section className="system-overview">
        <article className="system-overview-card">
          <div className="system-overview-icon">
            <ShieldCheck size={20} />
          </div>
          <div>
            <span>Overall system status</span>
            <strong
              className={
                !loading && data.status === 'UP'
                  ? 'system-text-up'
                  : 'system-text-down'
              }
            >
              {loading ? 'Checking...' : data.status}
            </strong>
          </div>
        </article>

        <article className="system-overview-card">
          <div className="system-overview-icon">
            <Server size={20} />
          </div>
          <div>
            <span>Healthy services</span>
            <strong>
              {loading
                ? '—'
                : `${healthyServices} / ${data.services.length}`}
            </strong>
          </div>
        </article>

        <article className="system-overview-card">
          <div className="system-overview-icon">
            <Cpu size={20} />
          </div>
          <div>
            <span>Process CPU usage</span>
            <strong>
              {loading
                ? '—'
                : `${data.jvm.cpuUsagePercent.toFixed(1)}%`}
            </strong>
          </div>
        </article>

        <article className="system-overview-card">
          <div className="system-overview-icon">
            <Activity size={20} />
          </div>
          <div>
            <span>Active worker threads</span>
            <strong>
              {loading ? '—' : data.executor.activeThreads}
            </strong>
          </div>
        </article>
      </section>

      <section className="system-section">
        <div className="system-section-heading">
          <div>
            <h2>Infrastructure services</h2>
            <p>Live availability checks for Chronix and its dependencies.</p>
          </div>

          <span className="system-live-label">
            <span className="online-indicator" />
            LIVE
          </span>
        </div>

        <div className="system-services-grid">
          {loading && data.services.length === 0 ? (
            <div className="system-empty">Checking infrastructure...</div>
          ) : (
            data.services.map((service) => (
              <article className="system-service-card" key={service.name}>
                <div className="system-service-top">
                  <div className="system-service-icon">
                    <ServiceIcon name={service.name} />
                  </div>

                  <span
                    className={`system-status-pill ${
                      service.status === 'UP' ? 'is-up' : 'is-down'
                    }`}
                  >
                    {service.status === 'UP' ? (
                      <CheckCircle2 size={13} />
                    ) : (
                      <XCircle size={13} />
                    )}
                    {service.status}
                  </span>
                </div>

                <h3>{service.name}</h3>
                <p>{service.detail}</p>
              </article>
            ))
          )}
        </div>
      </section>

      <section className="system-resource-grid">
        <article className="panel system-resource-panel">
          <div className="panel-heading">
            <div>
              <h2>JVM memory</h2>
              <p>Heap memory used by this Chronix instance.</p>
            </div>
            <Cpu size={18} />
          </div>

          <div className="system-resource-value">
            {loading ? '—' : formatBytes(data.jvm.heapUsedBytes)}
            <span>
              {loading ? '' : ` / ${formatBytes(data.jvm.heapMaxBytes)}`}
            </span>
          </div>

          <div className="system-progress-track">
            <div
              className="system-progress-fill memory-fill"
              style={{ width: `${heapPercent}%` }}
            />
          </div>

          <div className="system-resource-footer">
            <span>Heap utilization</span>
            <strong>{loading ? '—' : `${heapPercent.toFixed(1)}%`}</strong>
          </div>
        </article>

        <article className="panel system-resource-panel">
          <div className="panel-heading">
            <div>
              <h2>Executor pool</h2>
              <p>Worker thread utilization and queue capacity.</p>
            </div>
            <Activity size={18} />
          </div>

          <div className="system-resource-value">
            {loading
              ? '—'
              : `${data.executor.activeThreads} / ${data.executor.maxPoolSize}`}
            <span> active threads</span>
          </div>

          <div className="system-progress-track">
            <div
              className="system-progress-fill executor-fill"
              style={{ width: `${executorPercent}%` }}
            />
          </div>

          <div className="system-resource-footer">
            <span>Core: {data.executor.corePoolSize}</span>
            <span>Pool size: {data.executor.poolSize}</span>
          </div>

          <div className="system-resource-stats">
            <div>
              <span>Queued tasks</span>
              <strong>{loading ? '—' : data.executor.queueSize}</strong>
            </div>
            <div>
              <span>Queue capacity</span>
              <strong>{loading ? '—' : data.executor.queueCapacity}</strong>
            </div>
            <div>
              <span>Available threads</span>
              <strong>{loading ? '—' : data.executor.availableThreads}</strong>
            </div>
          </div>
        </article>
      </section>

      <footer className="system-health-footer">
        <span>
          <Clock3 size={13} />
          Last checked:{' '}
          {data.checkedAt
            ? new Date(data.checkedAt).toLocaleTimeString()
            : 'Not checked yet'}
        </span>
        <span>Metrics describe the current application instance.</span>
      </footer>
    </div>
  )
}

export default SystemHealthPage