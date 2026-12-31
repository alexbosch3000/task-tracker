#!/bin/sh
# Starts the service. The OpenTelemetry agent is attached only when an OTLP endpoint is configured: an instance
# without a monitoring stack does not pay for it. Every other OTEL_* variable is read by the agent itself.
set -eu

if [ -n "${OTEL_EXPORTER_OTLP_ENDPOINT:-}" ]; then
  export OTEL_SERVICE_NAME="${OTEL_SERVICE_NAME:-task-tracker}"
  # Names of the ECS format, the one of the logs.
  export OTEL_INSTRUMENTATION_COMMON_LOGGING_TRACE_ID=trace.id
  export OTEL_INSTRUMENTATION_COMMON_LOGGING_SPAN_ID=span.id
  export OTEL_INSTRUMENTATION_COMMON_LOGGING_TRACE_FLAGS=trace.flags
  set -- -javaagent:/otel/opentelemetry-javaagent.jar "$@"
fi

# Half of the memory limit for the heap. The rest of the JVM takes up to 206 MB with the agent: decision 34.
exec java -XX:MaxRAMPercentage=50 "$@" -jar /app/task-tracker.jar
