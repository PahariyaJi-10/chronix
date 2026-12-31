import { useCallback, useEffect, useState } from 'react'
import type { ReactNode } from 'react'
import {
  Activity,
  AlertCircle,
  Clock3,
  Cpu,
  Database,
  LockKeyhole,
  RefreshCw,
  Server,
  ShieldCheck,
  SlidersHorizontal,
} from 'lucide-react'

interface Configuration {
  application: {
    name: string
    version: string
  }
  scheduler: {
    maxOccurrencesPerCycle: number
    dispatchIntervalSeconds: number
  }
  executor: {
    corePoolSize: number
    maxPoolSize: number
    queueCapacity: number
    jobTimeoutSeconds: number
  }
  reliability: {
    maxRetries: number
    lockDurationSeconds: number
  }
  retention: {
    executionHistoryDays: number
  }
}

function ConfigItem({
  label,
  value,
  description,
}: {
  label: string
  value: string | number
  description?: string
}) {
  return (
    <div className="config-item">
      <div>
        <strong>{label}</strong>
        {description && <span>{description}</span>}
      </div>
      <b>{value}</b>
    </div>
  )
}

function ConfigSection({
  icon,
  title,
  description,
  children,
}: {
  icon: ReactNode
  title: string
  description: string
  children: ReactNode
}) {
  return (
    <section className="settings-card">
      <div className="settings-card-heading">
        <div className="settings-section-icon">{icon}</div>
        <div>
          <h2>{title}</h2>
          <p>{description}</p>
        </div>
      </div>
      <div className="config-list">{children}</div>
    </section>
  )
}

export default function SettingsPage() {
  const [configuration, setConfiguration] =
    useState<Configuration | null>(null)
  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [error, setError] = useState('')

  const loadConfiguration = useCallback(async (manual = false) => {
    if (manual) {
      setRefreshing(true)
    } else {
      setLoading(true)
    }

    setError('')

    try {
      const response = await fetch('/api/system/configuration', {
        headers: {
          Accept: 'application/json',
        },
      })

      if (!response.ok) {
        throw new Error(
          `Configuration API returned HTTP ${response.status}`,
        )
      }

      const data = (await response.json()) as Configuration

      if (
        !data.application ||
        !data.scheduler ||
        !data.executor ||
        !data.reliability ||
        !data.retention
      ) {
        throw new Error('The configuration API returned an invalid response')
      }

      setConfiguration(data)
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : 'Unable to load system configuration',
      )
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  useEffect(() => {
    void loadConfiguration()
  }, [loadConfiguration])

  return (
    <div className="dashboard-content settings-page">
      <section className="page-heading">
        <div>
          <div className="eyebrow">
            <SlidersHorizontal size={13} />
            PLATFORM CONFIGURATION
          </div>
          <h1>Settings</h1>
          <p>
            Inspect the runtime configuration and operational limits
            of your Chronix platform.
          </p>
        </div>

        <div className="heading-actions">
          <span className="last-updated">
            <ShieldCheck size={14} />
            Read-only configuration
          </span>

          <button
            className="refresh-button"
            onClick={() => void loadConfiguration(true)}
            disabled={loading || refreshing}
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
            <strong>Unable to load configuration</strong>
            <span>{error}</span>
          </div>
          <button
            onClick={() => void loadConfiguration(true)}
            disabled={refreshing}
          >
            Retry
          </button>
        </div>
      )}

      {loading && !configuration ? (
        <div className="settings-loading">
          <RefreshCw size={20} className="spinning" />
          Loading configuration...
        </div>
      ) : configuration ? (
        <>
          <section className="settings-overview">
            <div className="settings-overview-icon">
              <Server size={21} />
            </div>

            <div>
              <span>APPLICATION</span>
              <h2>{configuration.application.name}</h2>
              <p>
                Chronix platform · Version{' '}
                {configuration.application.version}
              </p>
            </div>

            <div className="settings-readonly">
              <span className="online-indicator" />
              Configuration loaded
            </div>
          </section>

          <div className="settings-grid">
            <ConfigSection
              icon={<Clock3 size={19} />}
              title="Scheduler"
              description="Job dispatch and scheduling limits"
            >
              <ConfigItem
                label="Dispatch interval"
                value={`${configuration.scheduler.dispatchIntervalSeconds} seconds`}
                description="Time between scheduler cycles"
              />

              <ConfigItem
                label="Maximum occurrences"
                value={configuration.scheduler.maxOccurrencesPerCycle}
                description="Maximum occurrences created per cycle"
              />
            </ConfigSection>

            <ConfigSection
              icon={<Cpu size={19} />}
              title="Executor"
              description="Worker pool and execution capacity"
            >
              <ConfigItem
                label="Core threads"
                value={configuration.executor.corePoolSize}
                description="Minimum worker threads"
              />

              <ConfigItem
                label="Maximum threads"
                value={configuration.executor.maxPoolSize}
                description="Maximum worker threads"
              />

              <ConfigItem
                label="Queue capacity"
                value={configuration.executor.queueCapacity}
                description="Maximum queued tasks"
              />

              <ConfigItem
                label="Job timeout"
                value={`${configuration.executor.jobTimeoutSeconds} seconds`}
                description="Execution timeout threshold"
              />
            </ConfigSection>

            <ConfigSection
              icon={<LockKeyhole size={19} />}
              title="Reliability"
              description="Retry and distributed coordination"
            >
              <ConfigItem
                label="Maximum retries"
                value={configuration.reliability.maxRetries}
                description="Maximum retry attempts configured in execution logic"
              />

              <ConfigItem
                label="Distributed lock duration"
                value={`${configuration.reliability.lockDurationSeconds} seconds`}
                description="Job lock lease duration"
              />
            </ConfigSection>

            <ConfigSection
              icon={<Database size={19} />}
              title="Data retention"
              description="Execution history lifecycle"
            >
              <ConfigItem
                label="Execution history"
                value={`${configuration.retention.executionHistoryDays} days`}
                description="Configured execution history retention period"
              />
            </ConfigSection>
          </div>

          <div className="settings-note">
            <Activity size={17} />
            <p>
              These values reflect the application configuration.
              Changes must be made through the application configuration
              and deployment process. This page does not modify runtime
              settings.
            </p>
          </div>
        </>
      ) : (
        <div className="settings-loading">
          No configuration data is available.
        </div>
      )}
    </div>
  )
}