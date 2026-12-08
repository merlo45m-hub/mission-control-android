# Coder Workspace Template for Mission Control Android Build Agent
# Usage: coder template init https://github.com/your-org/mission-control-android.git --parameter=github_repo=owner/repo

terraform {
  required_version = ">= 1.5"
  required_providers {
    coder = {
      source  = "coder/coder"
      version = ">= 1.40"
    }
  }
}

variable "github_repo" {
  description = "GitHub repository in owner/repo format"
  type        = string
}

variable "github_branch" {
  description = "GitHub branch to build"
  type        = string
  default     = "main"
}

variable "agent_tag" {
  description = "Tag for the Coder agent"
  type        = string
  default     = "mission-control-android"
}

resource "coder_agent" "android_builder" {
  # Use the Android SDK image with OpenJDK 21 + Android SDK 35
  image = "ghcr.io/cirruslabs/android-sdk:35"

  # Shallow clone the target repo
  startup_script = <<-EOT
    #!/bin/bash
    set -euo pipefail

    # Clone shallowly
    git clone --depth 1 --branch "${var.github_branch}" "https://github.com/${var.github_repo}.git" ~/workspace

    # Install coder-threshold-sync script
    cat > /usr/local/bin/coder-threshold-sync <<'SCRIPT'
#!/bin/bash
set -euo pipefail
cd ~/workspace || exit 1

# Stage all changes
git add -A

# Check if there are any changes to commit
if git diff --cached --quiet; then
    echo "No changes to commit"
    exit 0
fi

# Commit with timestamp
git commit -m "chore: auto-sync $(date -u +'%Y-%m-%dT%H:%M:%SZ')" || true

# Push to remote
git push origin HEAD:${var.github_branch} || {
    echo "Push failed - may need manual intervention"
    exit 1
}

# Output the HEAD SHA for Coder metadata
git rev-parse HEAD
SCRIPT

    chmod +x /usr/local/bin/coder-threshold-sync
  EOT

  # Metadata blocks polled by the Android app
  metadata = {
    # Disk usage in MB (polled every 30s)
    disk_used_mb = "du -sm ~/workspace | awk '{print $1}'"

    # Git HEAD SHA (polled every 15s)
    git_head_sha = "git -C ~/workspace rev-parse HEAD 2>/dev/null || echo 'none'"

    # Uncommitted file count (polled every 15s)
    dirty_files_count = "git -C ~/workspace status --porcelain | wc -l"
  }
}

output "workspace_url" {
  value = coder_agent.android_builder.workspace_url
}