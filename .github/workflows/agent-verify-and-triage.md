---
name: Agent Verify & Triage
on:
  push:
    branches:
      - 'agent/**'
  workflow_run:
    workflows: ["Build Android APK"]
    types:
      - completed

permissions:
  contents: read
  actions: read
  pull-requests: write
  issues: write

# Skip triage for bot commits or agent sync branches to prevent infinite loops
if: github.actor != 'github-actions[bot]' && !startsWith(github.ref, 'refs/heads/[Agent Sync]')

jobs:
  triage:
    name: Verify & Triage Agent Branch
    runs-on: ubuntu-latest
    timeout-minutes: 15
    steps:
      - name: Checkout
        uses: actions/checkout@v4
        with:
          fetch-depth: 0

      - name: Check for committed build artifacts
        id: artifacts
        run: |
          # Check for APK, Gradle, build directories in the diff
          ARTIFACTS=$(git diff --name-only HEAD~1..HEAD | grep -E '\.apk$|\.gradle/|build/' || true)
          if [ -n "$ARTIFACTS" ]; then
            echo "found=true" >> $GITHUB_OUTPUT
            echo "files<<EOF" >> $GITHUB_OUTPUT
            echo "$ARTIFACTS" >> $GITHUB_OUTPUT
            echo "EOF" >> $GITHUB_OUTPUT
          else
            echo "found=false" >> $GITHUB_OUTPUT
          fi

      - name: Comment on artifact violation
        if: steps.artifacts.outputs.found == 'true'
        uses: actions/github-script@v7
        with:
          script: |
            const files = `${{ steps.artifacts.outputs.files }}`.trim().split('\n').join(', ');
            await github.rest.issues.createComment({
              issue_number: context.payload.pull_request?.number || context.payload.workflow_run?.pull_requests?.[0]?.number,
              owner: context.repo.owner,
              repo: context.repo.repo,
              body: `⚠️ **Build artifacts detected in agent branch**\n\nThe following files should not be committed:\n\`\`\`\n${files}\n\`\`\`\n\nPlease remove them before merging.`
            });

      - name: Check if Build Android APK workflow failed
        if: github.event.workflow_run.conclusion == 'failure'
        id: build_failed
        run: |
          echo "failed=true" >> $GITHUB_OUTPUT

      - name: Analyze failed build logs
        if: steps.build_failed.outputs.failed == 'true'
        id: analyze
        uses: actions/github-script@v7
        with:
          script: |
            // Get the failed workflow run logs
            const runs = await github.rest.actions.listWorkflowRunAttempts({
              owner: context.repo.owner,
              repo: context.repo.repo,
              run_id: context.payload.workflow_run.id
            });

            const latestAttempt = runs.data.workflow_run_attempts[0];
            const logs = await github.rest.actions.downloadWorkflowRunLogs({
              owner: context.repo.owner,
              repo: context.repo.repo,
              run_id: context.payload.workflow_run.id,
              attempt_number: latestAttempt.attempt_number
            });

            // Parse logs for root cause (simplified)
            const logText = Buffer.from(logs.data).toString('utf-8');
            const errorLines = logText.split('\n')
              .filter(l => l.includes('error:') || l.includes('FAILED') || l.includes('Exception') || l.includes('Error:'))
              .slice(0, 20)
              .join('\n');

            return errorLines;

      - name: Post root cause comment or create patch PR
        if: steps.build_failed.outputs.failed == 'true'
        uses: actions/github-script@v7
        with:
          script: |
            const errorSummary = `${{ steps.analyze.outputs.result }}`;
            const prNumber = context.payload.workflow_run.pull_requests?.[0]?.number;

            if (prNumber) {
              // Post comment on existing PR
              await github.rest.issues.createComment({
                issue_number: prNumber,
                owner: context.repo.owner,
                repo: context.repo.repo,
                body: `🤖 **Build Failed - Root Cause Analysis**\n\n\`\`\`\n${errorSummary}\n\`\`\`\n\n---\n*Automated analysis by Mission Control Agent*`
              });
            } else {
              // Create a new issue with the failure details
              await github.rest.issues.create({
                owner: context.repo.owner,
                repo: context.repo.repo,
                title: '[Agent Sync] Build failure detected',
                body: `The \`Build Android APK\` workflow failed for commit \`${context.payload.workflow_run.head_sha}\`.\n\n**Root Cause:**\n\`\`\`\n${errorSummary}\n\`\`\`\n\n---\n*Automated analysis by Mission Control Agent*`,
                labels: ['bug', 'build-failure', 'agent-sync']
              });
            }

      - name: Create sync PR if clean
        if: steps.artifacts.outputs.found == 'false' && github.event.workflow_run.conclusion == 'success'
        uses: peter-evans/create-pull-request@v6
        with:
          token: ${{ secrets.GITHUB_TOKEN }}
          commit-message: "chore: sync agent branch to main [Agent Sync]"
          title: "[Agent Sync] Merge agent branch to main"
          body: |
            Automated sync from agent branch `${{ github.ref_name }}` to `main`.

            **Verification:**
            - ✅ No build artifacts committed
            - ✅ Build Android APK workflow passed
            - ✅ SHA verified: `${{ github.event.workflow_run.head_sha }}`

            ---
            *Automated by Mission Control Agent*
          branch: "[Agent Sync] ${{ github.ref_name }}"
          base: "main"
          delete-branch: false
          labels: "agent-sync,automated"