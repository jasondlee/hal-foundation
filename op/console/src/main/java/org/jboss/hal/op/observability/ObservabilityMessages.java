/*
 *  Copyright 2026 Red Hat
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package org.jboss.hal.op.observability;

import org.jboss.elemento.i18n.Message;
import org.jboss.elemento.i18n.MessageBundle;

/** Labels and status messages for the observability navigation and page. */
@MessageBundle(namespace = "hal")
public interface ObservabilityMessages {

    /** Returns the console's observability message bundle. */
    static ObservabilityMessages observabilityMsg() {
        return ObservabilityMessagesImpl.INSTANCE;
    }

    /** Title of the page and navigation item. */
    @Message("Observability")
    String observability();

    /** Label for the server and deployment selection. */
    @Message("Scope")
    String scope();

    /** Server scope, excluding deployments. */
    @Message("Server")
    String server();

    /** Label for the metric producer selection. */
    @Message("Metric source")
    String metricSource();

    /** Option for metrics from every active capture source. */
    @Message("All sources")
    String allSources();

    /** Heading of the captured metrics area. */
    @Message("Metrics")
    String metrics();

    /** Heading of the captured traces area. */
    @Message("Traces")
    String traces();

    /** Label of the control that reloads capture. */
    @Message("Refresh")
    String refresh();

    /** Label of the option for scheduled refresh. */
    @Message("Live refresh")
    String liveRefresh();

    /** Label of the metric name search field. */
    @Message("Filter metrics")
    String filterMetrics();

    /** Initial state displayed during the first capture request. */
    @Message("Loading telemetry…")
    String loading();

    /** Explains why the capture endpoint cannot be used for a domain controller. */
    @Message("Local telemetry capture is available on standalone WildFly servers.")
    String standaloneOnly();

    /** Explains why the console cannot retrieve the selected capture. */
    @Message("Access to local telemetry was denied.")
    String accessDenied();

    /** Explains the absence of the capture management operation. */
    @Message("The local observability subsystem is unavailable on this server.")
    String unavailable();

    /** Provides context for an unclassified management failure. */
    @Message("Unable to read local telemetry.")
    String readFailed();

    /** Explains partial scope discovery when the management request fails. */
    @Message("Unable to list deployments. Server telemetry is still available.")
    String deploymentsUnavailable();

    /** Empty state for recent metrics. */
    @Message("No recent metric samples for this selection.")
    String noMetrics();

    /** Empty state for recent traces. */
    @Message("No recent traces for this scope.")
    String noTraces();

    /** Status text for an evicting capture buffer. */
    @Message("{count} samples dropped")
    String dropped(long count);

    /** Explains the metric card display limit. */
    @Message("Showing {count} meters. Filter by name to narrow the results.")
    String metricLimit(int count);

    /** Caption of a time series with its latest reading. */
    @Message("Current value")
    String currentValue();

    /** Caption of an interval-normalized counter chart. */
    @Message("{unit} per second")
    String rate(String unit);

    /** Unit numerator for an instrument that reports an unlabeled count. */
    @Message("Events")
    String events();

    /** Column heading for the original counter reading. */
    @Message("Cumulative total")
    String cumulativeTotal();

    /** Column heading for the original count from a delta aggregation. */
    @Message("Interval total")
    String intervalTotal();

    /** Caption for values that describe a change within one interval. */
    @Message("Change per interval")
    String intervalChange();

    /** Names the average line on a distribution chart. */
    @Message("Mean")
    String mean();

    /** Names the maximum line on a distribution chart. */
    @Message("Max")
    String maximum();

    /** Describes an interval distribution when maxima are available. */
    @Message("Mean and max per interval")
    String meanAndMax();

    /** Describes an interval distribution when only totals are available. */
    @Message("Mean per interval")
    String meanOnly();

    /** Describes a distribution when percentiles are available. */
    @Message("{statistics} and percentiles per interval")
    String withPercentiles(String statistics);

    /** Names the mean and maximum together for a chart that also shows percentiles. */
    @Message("Mean, max")
    String meanMax();

    /** Caption of the running-task count trend. */
    @Message("Tasks running")
    String activeTasks();

    /** Explains why a derived trend has no points yet. */
    @Message("Waiting for a complete measurement interval.")
    String incompleteInterval();

    /** Column name for the collected statistic in a custom meter. */
    @Message("Statistic")
    String statistic();

    /** Column name for the dimensions of a custom meter reading. */
    @Message("Labels")
    String labels();

    /** Names a series that has no tag dimensions. */
    @Message("No labels")
    String noLabels();

    /** Caption of a utilization dial scaled to the available capture. */
    @Message("Current value · Dial scaled to recent peak")
    String utilization();

    /** Caption of a ratio gauge with a fixed percentage scale. */
    @Message("Current value · Out of 100%")
    String ratioScale();

    /** Caption identifying the companion metric used for a gauge ceiling. */
    @Message("Current value · Scaled by {meter}")
    String companionScale(String meter);

    /** Accessible summary of the latest value and the dial limits. */
    @Message("Current value {value}, scale {minimum} to {maximum}")
    String utilizationReading(String value, String minimum, String maximum);

    /** Caption describing the histogram's horizontal bars. */
    @Message("Recordings per bucket")
    String recordingsPerBucket();

    /** Number of recordings represented by the displayed bucket counts. */
    @Message("{count} recorded")
    String recorded(long count);

    /** Label for a histogram with a single unbounded bucket. */
    @Message("All values")
    String allValues();

    /** Name of a trace in the dashboard list. */
    @Message("Trace")
    String trace();

    /** Identifier shared across the spans of a trace. */
    @Message("Trace ID")
    String traceId();

    /** Identifier of an individual span. */
    @Message("Span ID")
    String spanId();

    /** Identifier of the span that initiated this span. */
    @Message("Parent span")
    String parentSpan();

    /** Heading for the start time of a trace. */
    @Message("Started")
    String started();

    /** Heading for the elapsed time of a trace or span. */
    @Message("Duration")
    String duration();

    /** Heading for the status of a trace or span. */
    @Message("Status")
    String status();

    /** Label of the metric graph tab. */
    @Message("Chart")
    String chart();

    /** Label of the recorded metric samples tab. */
    @Message("Data")
    String data();

    /** Heading for a metric sample's timestamp. */
    @Message("Time")
    String time();

    /** Heading for a recorded metric value. */
    @Message("Value")
    String value();

    /** Heading and accessible name for the trace timing view. */
    @Message("Span waterfall")
    String waterfall();

    /** Heading of the span details table. */
    @Message("Span attributes")
    String spanAttributes();

    /** Span start offset relative to the earliest available span and the span duration. */
    @Message("+{offset} ms · {duration} ms")
    String spanTime(String offset, String duration);
}
