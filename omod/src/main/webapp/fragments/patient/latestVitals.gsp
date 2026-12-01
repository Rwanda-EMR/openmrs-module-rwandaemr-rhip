<%
ui.includeCss("rwandaemr", "hie/hie.css")
def title = ui.message(config.label ? config.label : "rwandaemr.vitals.latest", "LATEST VITALS").toUpperCase()
%>
<div class="info-section rwandaemr-latest-vitals">
    <div class="info-header">
        <i class="icon-heart"></i>
        <h3>${ title }</h3>
    </div>
    <div class="info-body">
        <% if (!hasVitals) { %>
            <p class="rwandaemr-latest-vitals-empty">${ ui.message("rwandaemr.vitals.none", "No vital signs recorded yet.") }</p>
        <% } else { %>
            <% if (recordedAt) { %>
            <div class="rwandaemr-latest-vitals-meta">
                <i class="icon-time"></i>
                ${ ui.message("rwandaemr.vitals.recordedAt", "Recorded") }:
                <strong>${ ui.format(recordedAt) }</strong>
            </div>
            <% } %>
            <table class="rwandaemr-latest-vitals-table" aria-label="Latest vital signs">
                <thead>
                    <tr>
                        <th scope="col">${ ui.message("rwandaemr.vitals.vital", "Vital") }</th>
                        <th scope="col">${ ui.message("rwandaemr.vitals.value", "Value") }</th>
                    </tr>
                </thead>
                <tbody>
                    <% vitalRows.each { row -> %>
                    <tr class="${ row.hasValue() ? '' : 'is-empty' }">
                        <td>
                            <span class="rwandaemr-vital-label">${ ui.encodeHtmlContent(row.label) }</span>
                            <span class="rwandaemr-vital-abbr">${ ui.encodeHtmlContent(row.shortLabel) }</span>
                        </td>
                        <td>
                            <span class="rwandaemr-vital-value">${ ui.encodeHtmlContent(row.displayValue) }</span>
                            <% if (row.hasValue() && row.unit) { %>
                            <span class="rwandaemr-vital-unit">${ ui.encodeHtmlContent(row.unit) }</span>
                            <% } %>
                        </td>
                    </tr>
                    <% } %>
                </tbody>
            </table>
        <% } %>
    </div>
</div>
