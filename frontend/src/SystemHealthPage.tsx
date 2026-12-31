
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
  Zap,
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
  if (name.includes('Instance')) return <Server size={19} />
  return <Zap size={19} />
}

function SystemHealthPage() {
  const [data, setData] = useState<SystemHealth | null>(null)
  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [error, setError] = useState('')

  const loadHealth = useCallback(async (manual = false) => {
    if (manual) setRefreshing(true)

    try {
      const response = await fetch('/api/system/health', {
        headers: { Accept: 'application/json' },
      })

      if (!response.ok) {
        throw new Error(`Health API returned HTTP ${response.status}`)
      }

      const result = (await response.json()) as SystemHealth
      setData(result)
      setError('')
    } catch (err) {
      setError(
        err instanceof Error ? err.message : 'Unable to retrieve system health.',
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

  const services = data?.services ?? []
  const healthyServices = services.filter((service) => service.status === 'UP').length
  const allHealthy = data?.status === 'UP' && healthyServices === services.length
  const heapPercent =
    data && data.jvm.heapMaxBytes > 0
      ? Math.min(100, (data.jvm.heapUsedBytes / data.jvm.heapMaxBytes) * 100)
      : 0
  const executorPercent =
    data && data.executor.maxPoolSize > 0
      ? Math.min(100, (data.executor.activeThreads / data.executor.maxPoolSize) * 100)
      : 0
  const queuePercent =
    data && data.executor.queueCapacity > 0
      ? Math.min(100, (data.executor.queueSize / data.executor.queueCapacity) * 100)
      : 0

  const checkedTime = data?.checkedAt
    ? new Date(data.checkedAt).toLocaleTimeString()
    : 'Not checked yet'

  return (
    <div className="dashboard-content system-health-page">
      <section className="system-health-heading">
        <div>
          <div className="system-health-eyebrow">
            <ShieldCheck size={14} />
            INFRASTRUCTURE
          </div>
          <h1>System Health</h1>
          <p>Monitor your application, infrastructure and execution resources.</p>
        </div>

        <div className="system-health-heading-actions">
          <div className="system-health-refresh-info">
            <span className="system-health-live-dot" />
            Auto-refresh · 5 sec
          </div>
          <button
            className="system-health-refresh"
            onClick={() => void loadHealth(true)}
            disabled={refreshing}
          >
            <RefreshCw size={15} className={refreshing ? 'spinning' : ''} />
            {refreshing ? 'Refreshing' : 'Refresh'}
          </button>
        </div>
      </section>

      {error && (
        <div className={`system-health-alert ${data ? 'is-stale' : ''}`}>
          <AlertCircle size={18} />
          <div>
            <strong>
              {data ? 'Unable to refresh system health' : 'Unable to retrieve system health'}
            </strong>
            <span>
              {data
                ? `${error}. Showing the last successful check from ${checkedTime}.`
                : error}
            </span>
          </div>
          <button onClick={() => void loadHealth(true)}>Retry</button>
        </div>
      )}

      {!data && loading ? (
        <div className="system-health-loading">
          <RefreshCw size={22} className="spinning" />
          <strong>Checking infrastructure</strong>
          <span>Connecting to Chronix and its dependencies...</span>
        </div>
      ) : !data ? (
        <div className="system-health-loading">
          <AlertCircle size={24} />
          <strong>Health information unavailable</strong>
          <span>Check your connection and try again.</span>
          <button onClick={() => void loadHealth(true)}>Try again</button>
        </div>
      ) : (
        <>
          <section className="system-health-summary">
            <article className="system-health-status-card">
              <div className={`system-health-status-icon ${allHealthy ? 'healthy' : 'degraded'}`}>
                {allHealthy ? <ShieldCheck size={23} /> : <AlertCircle size={23} />}
              </div>
              <div>
                <span className="system-health-label">Overall status</span>
                <strong className={allHealthy ? 'system-health-good' : 'system-health-warning'}>
                  {allHealthy ? 'All systems operational' : 'System degraded'}
                </strong>
                <small>{healthyServices} of {services.length} services healthy</small>
              </div>
            </article>

            <article className="system-health-kpi">
              <div className="system-health-kpi-icon"><Server size={18} /></div>
              <span className="system-health-label">Services online</span>
              <strong>{healthyServices}<small> / {services.length}</small></strong>
            </article>

            <article className="system-health-kpi">
              <div className="system-health-kpi-icon"><Cpu size={18} /></div>
              <span className="system-health-label">Process CPU</span>
              <strong>{data.jvm.cpuUsagePercent.toFixed(1)}<small>%</small></strong>
            </article>

            <article className="system-health-kpi">
              <div className="system-health-kpi-icon"><Activity size={18} /></div>
              <span className="system-health-label">Active workers</span>
              <strong>{data.executor.activeThreads}<small> / {data.executor.maxPoolSize}</small></strong>
            </article>
          </section>

          <section className="system-health-panel">
            <div className="system-health-panel-heading">
              <div>
                <span className="system-health-section-kicker">DEPENDENCIES</span>
                <h2>Infrastructure services</h2>
                <p>Availability of your application and connected services.</p>
              </div>
              <span className="system-health-count">
                {healthyServices}/{services.length} healthy
              </span>
            </div>

            <div className="system-health-service-list">
              {services.map((service) => (
                <div className="system-health-service-row" key={service.name}>
                  <div className="system-health-service-icon">
                    <ServiceIcon name={service.name} />
                  </div>
                  <div className="system-health-service-info">
                    <strong>{service.name}</strong>
                    <span>{service.detail}</span>
                  </div>
                  <span className={`system-health-service-status ${service.status === 'UP' ? 'up' : 'down'}`}>
                    {service.status === 'UP'
                      ? <CheckCircle2 size={14} />
                      : <XCircle size={14} />}
                    {service.status}
                  </span>
                </div>
              ))}
            </div>
          </section>

          <section className="system-health-panel">
            <div className="system-health-panel-heading">
              <div>
                <span className="system-health-section-kicker">PERFORMANCE</span>
                <h2>Resource utilization</h2>
                <p>Memory, worker capacity and execution queue usage.</p>
              </div>
              <Activity size={19} className="system-health-heading-icon" />
            </div>

            <div className="system-health-resource-grid">
              <article className="system-health-resource">
                <div className="system-health-resource-title">
                  <div className="system-health-resource-icon memory"><Cpu size={18} /></div>
                  <div>
                    <strong>JVM heap memory</strong>
                    <span>Application memory consumption</span>
                  </div>
                </div>
                <div className="system-health-resource-number">
                  {formatBytes(data.jvm.heapUsedBytes)}
                  <span> / {formatBytes(data.jvm.heapMaxBytes)}</span>
                </div>
                <div className="system-health-track">
                  <div className="system-health-fill memory" style={{ width: `${heapPercent}%` }} />
                </div>
                <div className="system-health-resource-bottom">
                  <span>Heap utilization</span>
                  <strong>{heapPercent.toFixed(1)}%</strong>
                </div>
              </article>

              <article className="system-health-resource">
                <div className="system-health-resource-title">
                  <div className="system-health-resource-icon workers"><Zap size={18} /></div>
                  <div>
                    <strong>Executor pool</strong>
                    <span>Background job worker capacity</span>
                  </div>
                </div>
                <div className="system-health-resource-number">
                  {data.executor.activeThreads}
                  <span> / {data.executor.maxPoolSize} active threads</span>
                </div>
                <div className="system-health-track">
                  <div className="system-health-fill workers" style={{ width: `${executorPercent}%` }} />
                </div>
                <div className="system-health-resource-bottom">
                  <span>Thread utilization</span>
                  <strong>{executorPercent.toFixed(1)}%</strong>
                </div>
                <div className="system-health-mini-stats">
                  <div><span>Core threads</span><strong>{data.executor.corePoolSize}</strong></div>
                  <div><span>Pool size</span><strong>{data.executor.poolSize}</strong></div>
                  <div><span>Available</span><strong>{data.executor.availableThreads}</strong></div>
                </div>
              </article>

              <article className="system-health-resource system-health-queue">
                <div className="system-health-resource-title">
                  <div className="system-health-resource-icon queue"><Gauge size={18} /></div>
                  <div>
                    <strong>Task queue</strong>
                    <span>Pending executor tasks</span>
                  </div>
                </div>
                <div className="system-health-resource-number">
                  {data.executor.queueSize}
                  <span> / {data.executor.queueCapacity} queued tasks</span>
                </div>
                <div className="system-health-track">
                  <div className="system-health-fill queue" style={{ width: `${queuePercent}%` }} />
                </div>
                <div className="system-health-resource-bottom">
                  <span>Queue utilization</span>
                  <strong>{queuePercent.toFixed(1)}%</strong>
                </div>
              </article>
            </div>
          </section>

          <footer className="system-health-meta">
            <span><Clock3 size={14} /> Last successful check: {checkedTime}</span>
            <span>Metrics describe this Chronix instance.</span>
          </footer>
        </>
      )}
    </div>
  )
}

export default SystemHealthPage
