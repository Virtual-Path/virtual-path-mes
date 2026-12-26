{{- define "vpm.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{- define "vpm.fullname" -}}
{{- if .Values.fullnameOverride -}}
{{- .Values.fullnameOverride | trunc 63 | trimSuffix "-" -}}
{{- else -}}
{{- $name := default .Chart.Name .Values.nameOverride -}}
{{- if contains $name .Release.Name -}}
{{- .Release.Name | trunc 63 | trimSuffix "-" -}}
{{- else -}}
{{- printf "%s-%s" .Release.Name $name | trunc 63 | trimSuffix "-" -}}
{{- end -}}
{{- end -}}
{{- end -}}

{{- define "vpm.labels" -}}
helm.sh/chart: {{ .Chart.Name }}-{{ .Chart.Version | replace "+" "_" }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
app.kubernetes.io/part-of: virtual-path-mes
{{- end -}}

{{- define "vpm.selectorLabels" -}}
app.kubernetes.io/name: {{ include "vpm.name" .root }}
app.kubernetes.io/instance: {{ .root.Release.Name }}
app.kubernetes.io/component: {{ .component }}
{{- end -}}

{{- define "vpm.serviceName" -}}
{{- printf "mes-%s" . -}}
{{- end -}}

{{- define "vpm.image" -}}
{{- $app := .app -}}
{{- $root := .root -}}
{{- if eq $app.kind "python" -}}
{{- printf "%s-ai:%s" (default $root.Values.image.repository $app.imageRepository) (default $root.Values.image.tag $app.imageTag) -}}
{{- else if eq $app.kind "nginx" -}}
{{- printf "%s-frontend:%s" (default $root.Values.image.repository $app.imageRepository) (default $root.Values.image.tag $app.imageTag) -}}
{{- else -}}
{{- printf "%s-%s:%s" (default $root.Values.image.repository $app.imageRepository) .name (default $root.Values.image.tag $app.imageTag) -}}
{{- end -}}
{{- end -}}

{{- define "vpm.secretName" -}}
{{- if .Values.existingSecret -}}
{{- .Values.existingSecret -}}
{{- else -}}
{{- printf "%s-secrets" (include "vpm.fullname" .) -}}
{{- end -}}
{{- end -}}
