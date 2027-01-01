package com.isycat.ditto.github.ui.words

/** What the git panel and its dialogs say in traditional Chinese, as a Fluent file: each message under the English it says, named by its [toolkit.text.messageId]. */
internal const val TRADITIONAL_CHINESE_GIT_WORDS: String = $$"""
# {count} days
count-days-2a7dbeef = { $count } 天

# yesterday
yesterday-63fe3327 = 昨天

# just now
just-now-a715ef0f = 剛剛

# {count} min
count-min-ec3dbac0 = { $count } 分鐘

# {count} h
count-h-dee03e6c = { $count } 小時

# {day}, {time}
day-time-7a3b392c = { $day } { $time }

# today
today-420372be = 今天

# Git problem: {why}
git-problem-why-1c4eefb6 = Git 發生問題：{ $why }

# Enter a commit message first
enter-a-commit-message-first-55e4a6ee = 請先輸入提交說明

# Stage at least one change before committing
stage-at-least-one-change-77e7eb15 = 提交前請至少暫存一項變更

# Enter a valid Git URL or HTTPS link
enter-a-valid-git-url-29f27c41 = 請輸入有效的 Git 網址或 HTTPS 連結

# Project updated on disk, but could not be reloaded: {why}
project-updated-on-disk-but-41bf0029 = 專案已在磁碟上更新，但無法重新載入：{ $why }

# The branches are read from GitHub.
the-branches-are-read-from-aa1bf265 = 分支從 GitHub 讀取。

# Filter branches…
filter-branches-2f7712cd = 篩選分支…

# New branch…
new-branch-b62cc807 = 新增分支…

# Local ({count})
local-count-f6fde8f2 = 本機 ({ $count })

# Branches ({count})
branches-count-2fa7c9a3 = 分支 ({ $count })

# Remote ({count})
remote-count-08fbdd55 = 遠端 ({ $count })

# Tags ({count})
tags-count-4840c6ca = 標籤 ({ $count })

# New tag…
new-tag-fb702485 = 新增標籤…

# No tags yet
no-tags-yet-5ee1d055 = 還沒有標籤

# Switch
switch-d9f3d991 = 切換

# New branch from here
new-branch-from-here-010a5205 = 從此處新增分支

# Rename
rename-c80631f3 = 重新命名

# Delete
delete-5797ea6a = 刪除

# Checkout locally
checkout-locally-9b3a8f71 = 簽出到本機

# Branch from tag
branch-from-tag-3c8205cf = 從標籤新增分支

# Merge into {branch}
merge-into-branch-7b8bf031 = 合併到 { $branch }

# Conflicts ({count})
conflicts-count-61b41606 = 衝突 ({ $count })

# Abort merge
abort-merge-1d3cfe29 = 中止合併

# Abort revert
abort-revert-46cd09b5 = 中止還原

# Keep ours
keep-ours-62c1b37f = 保留我方

# Keep theirs
keep-theirs-27b77025 = 保留對方

# Staged ({count})
staged-count-fe2bb7ed = 已暫存 ({ $count })

# Unstage all
unstage-all-7872b607 = 全部取消暫存

# Unstage
unstage-369eb574 = 取消暫存

# Changes ({count})
changes-count-53656e94 = 變更 ({ $count })

# Stage all
stage-all-948c78f2 = 全部暫存

# Discard
discard-1e706c21 = 捨棄

# Stage
stage-2e160bcd = 暫存

# Commit
commit-7960de1c = 提交

# Commit ({count})
commit-count-4290404e = 提交 ({ $count })

# Unsaved edits in open document
unsaved-edits-in-open-document-5992d042 = 開啟的文件中有未儲存的編輯

# Save
save-4d2d5d68 = 儲存

# Save & commit
save-commit-0f6adcfb = 儲存並提交

# Nothing to commit
nothing-to-commit-d4404fa0 = 沒有可提交的內容

# Loading diff…
loading-diff-c4eac624 = 正在載入差異…

# Nothing to show here
nothing-to-show-here-e5d6d29e = 這裡沒有可顯示的內容

# Ours
ours-00e5729e = 我方

# Theirs
theirs-79baa09c = 對方

# Commit message…
commit-message-08a9a36f = 提交說明…

# Modified
modified-dd13a6b2 = 已修改

# Added
added-b35c3185 = 已新增

# Deleted
deleted-f225740a = 已刪除

# Renamed
renamed-78c010b5 = 已重新命名

# Untracked
untracked-58917de0 = 未追蹤

# Conflict
conflict-77d3e0ef = 衝突

# Unsaved or uncommitted changes
unsaved-or-uncommitted-changes-953995bc = 未儲存或未提交的變更

# Save & switch
save-switch-db66b936 = 儲存並切換

# Discard & switch
discard-switch-f60128e9 = 捨棄並切換

# Stash & switch
stash-switch-2e3229ac = 貯藏並切換

# Your open project has unsaved or uncommitted changes. Choose what to do before switching.
your-open-project-has-unsaved-22839b72 = 開啟的專案有未儲存或未提交的變更。切換前請選擇如何處理。

# Switch to {branch}?
switch-to-branch-dc6d71b7 = 切換到 { $branch }？

# Delete branch {branch}?
delete-branch-branch-30815df7 = 刪除分支 { $branch }？

# It is deleted on GitHub, for everyone. A branch with commits that are not merged stays.
it-is-deleted-on-github-245a64ea = 它會在 GitHub 上為所有人刪除。含有未合併提交的分支會保留。

# Unmerged commits on this branch will be refused unless deleted separately.
unmerged-commits-on-this-branch-2faebdff = 含有未合併提交的分支不會被刪除。

# Delete tag {tag}?
delete-tag-tag-5ec281a1 = 刪除標籤 { $tag }？

# It is deleted on GitHub, for everyone. The commit it names stays.
it-is-deleted-on-github-39673230 = 它會在 GitHub 上為所有人刪除。它所指的提交會保留。

# The commit it names stays.
the-commit-it-names-stays-2e7c056e = 它所指的提交會保留。

# Discard changes
discard-changes-690c678c = 捨棄變更

# Uncommitted edits to this file will be lost.
uncommitted-edits-to-this-file-d9eec0b5 = 此檔案未提交的編輯將遺失。

# Discard changes to {item}?
discard-changes-to-item-b0536a37 = 捨棄對 { $item } 的變更？

# Revert commit
revert-commit-a8eb4900 = 還原提交

# Revert
revert-a5822da3 = 還原

# Creates a new commit undoing the changes from this commit.
creates-a-new-commit-undoing-7163de21 = 建立一個新提交，復原此提交的變更。

# Revert {hash} ({subject})?
revert-hash-subject-9c7aa76d = 還原 { $hash } ({ $subject })？

# New branch
new-branch-8982d81b = 新增分支

# Create
create-990de47d = 建立

# Branch name
branch-name-636eca9c = 分支名稱

# Enter a valid branch name without spaces
enter-a-valid-branch-name-72396fda = 請輸入不含空格的有效分支名稱

# Based on
based-on-227ae265 = 基於

# Rename branch
rename-branch-efabf171 = 重新命名分支

# New tag
new-tag-d0a550a1 = 新增標籤

# Tag {target}
tag-target-981be18e = 為 { $target } 新增標籤

# Tag name
tag-name-e96325c2 = 標籤名稱

# Enter a valid tag name without spaces
enter-a-valid-tag-name-07e58d9a = 請輸入不含空格的有效標籤名稱

# Remote
remote-0da0f373 = 遠端

# Save remote
save-remote-059e4c6e = 儲存遠端

# Remote URL
remote-url-631e16fa = 遠端網址

# https://github.com/user/project or git@host:user/project.git
https-github-com-user-project-2012adc4 = https://github.com/user/project 或 git@host:user/project.git

# In Git panel
in-git-panel-d276d12c = 在 Git 面板中

# when a Git project is open
when-a-git-project-is-99cba23b = 開啟 Git 專案時

# Git: Commit
git-commit-b52b3a60 = Git: 提交

# Open Git changes to commit staged edits
open-git-changes-to-commit-90c11d9d = 開啟 Git 變更以提交已暫存的編輯

# Git: Switch branch
git-switch-branch-f182ab2f = Git: 切換分支

# Open Git branches to switch branches
open-git-branches-to-switch-6ba96910 = 開啟 Git 分支以切換分支

# Git: New branch
git-new-branch-f9e9b8ef = Git: 新增分支

# Create a new Git branch from HEAD
create-a-new-git-branch-8eab2092 = 從 HEAD 建立新的 Git 分支

# Git: Fetch
git-fetch-da8250b7 = Git: 擷取

# Fetch updates from the remote
fetch-updates-from-the-remote-2560942a = 從遠端擷取更新

# Git: Pull
git-pull-716ec8ea = Git: 拉取

# Pull updates from the remote
pull-updates-from-the-remote-d055cf27 = 從遠端拉取更新

# Git: Push
git-push-6f4e7219 = Git: 推送

# Push commits to the remote
push-commits-to-the-remote-30187c8b = 將提交推送到遠端

# Git: Refresh
git-refresh-421cdf08 = Git: 重新整理

# Refresh Git status, branches and log
refresh-git-status-branches-and-a4737fe9 = 重新整理 Git 狀態、分支和歷史記錄

# Git: Toggle panel
git-toggle-panel-be853213 = Git: 切換面板

# Fold or unfold the Git panel
fold-or-unfold-the-git-52a9ae18 = 摺疊或展開 Git 面板

# Git
git-b6b5540b = Git

# The history is read from GitHub.
the-history-is-read-from-cebc8003 = 歷史記錄從 GitHub 讀取。

# No commits yet
no-commits-yet-5e49bf52 = 還沒有提交

# Load more
load-more-2b7b053e = 載入更多

# Continue on GitHub
continue-on-github-967daa5c = 前往 GitHub 繼續

# Branch here
branch-here-2af8fc19 = 在此新增分支

# Tag…
tag-4befbd0f = 標籤…

# Copy hash
copy-hash-0efb1aac = 複製雜湊

# Copied {hash}
copied-hash-0530bc03 = 已複製 { $hash }

# Loading…
loading-2e7e4ae3 = 正在載入…

# Changed items ({count})
changed-items-count-4d5fe8ad = 變更的項目 ({ $count })

# Enter a valid directory name
enter-a-valid-directory-name-044835fa = 請輸入有效的目錄名稱

# A project is there already. Choose another directory.
a-project-is-there-already-5794e32c = 那裡已有專案。請選擇其他目錄。

# {repository} has no {app} project yet. Open a document and use Connect repository to put it there.
repository-has-no-app-project-433858a1 = { $repository } 中還沒有 { $app } 專案。請開啟文件並使用「連接儲存庫」將其放入。

# Which repository may {app} use?
which-repository-may-app-use-d6636370 = { $app } 可以使用哪個儲存庫？

# Which repository?
which-repository-150a52eb = 哪個儲存庫？

# Which project in {repository}?
which-project-in-repository-cb66fae3 = { $repository } 中的哪個專案？

# Where in {repository}?
where-in-repository-c5dec6ce = 放在 { $repository } 的哪裡？

# GitHub first asks if {app} may act for you, then you tick the repositories. {app} can read and push to every repository you tick, and no other. It never gets admin access.
github-first-asks-if-app-e412c302 = GitHub 會先詢問是否允許 { $app } 代表你操作，然後由你勾選儲存庫。{ $app } 只能讀取和推送你勾選的儲存庫，不能存取其他儲存庫，也絕不會取得管理員權限。

# I have chosen
i-have-chosen-3d4b2998 = 我已選擇

# Choose the repository on GitHub's page, then come back here.
choose-the-repository-on-github-65d17f92 = 請在 GitHub 頁面上選擇儲存庫，然後返回此處。

# Open
open-538b10e9 = 開啟…

# The document is saved there as a project. It is on GitHub once you commit it in the Git panel.
the-document-is-saved-there-13a5eafb = 文件會作為專案儲存在那裡。在 Git 面板中提交後即出現在 GitHub 上。

# Directory
directory-94226a28 = 目錄

# Top of the repository
top-of-the-repository-77ec317e = 儲存庫頂層

# Choose on GitHub
choose-on-github-07ad6fe0 = 在 GitHub 上選擇

# On GitHub, pick "Only select repositories" and choose the one your project is in or goes into.
on-github-pick-only-select-1f6bd8df = 在 GitHub 上選擇「Only select repositories」，然後選擇專案所在或要放入的儲存庫。

# {app} has no repository yet
app-has-no-repository-yet-bd57b8ef = { $app } 還沒有儲存庫

# Connect
connect-db89a899 = 連接

# Add another…
add-another-d60d9da3 = 新增其他儲存庫…

# Waiting for GitHub…
waiting-for-github-9163a29c = 正在等待 GitHub…

# Ask GitHub for access to {repository}?
ask-github-for-access-to-f01b2124 = 向 GitHub 請求存取 { $repository }？

# {app} is not signed in to GitHub any more. Your work is saved here meanwhile.
app-is-not-signed-in-655ab232 = { $app } 已不再登入 GitHub。你的工作已儲存在這裡。

# Disconnect {repository}?
disconnect-repository-1b6c5d22 = 中斷與 { $repository } 的連接？

# Disconnect
disconnect-da84790b = 中斷連接

# Permissions on GitHub
permissions-on-github-e32e3c23 = GitHub 上的權限

# Changes not committed: {count}. They will not be on GitHub.
changes-not-committed-count-they-42f1daba = 未提交的變更：{ $count }。它們不會出現在 GitHub 上。

# The files on GitHub stay. {app} forgets its copy here and its access. What is open stays open, unsaved until you save it somewhere.
the-files-on-github-stay-98fdb1dd = GitHub 上的檔案會保留。{ $app } 會忘記此處的副本和存取權限。已開啟的內容保持開啟，在您儲存到別處之前處於未儲存狀態。

# {repository} is disconnected here. GitHub could not be reached, so it was not told.
repository-is-disconnected-here-github-ebac8ca6 = { $repository } 已在這裡中斷連線。無法連線至 GitHub，因此尚未通知它。

# Open from GitHub…
open-from-github-54b9b19c = 從 GitHub 開啟…

# Connect repository…
connect-repository-85c124bb = 連接儲存庫…

# Disconnect repository…
disconnect-repository-88d37a55 = 中斷儲存庫連接…

# Save as
save-as-05e6edd8 = 另存新檔

# Project on GitHub…
project-on-github-6c1f0988 = GitHub 上的專案…

# GitHub gave no access: it was declined on its page.
github-gave-no-access-it-0925d040 = 存取已在 GitHub 頁面上被拒絕。

# GitHub's answer came too late. Try again.
github-s-answer-came-too-92fa6a35 = GitHub 的回應來得太晚。請再試一次。

# {app} has no access to this repository. Add it on GitHub, or pick another.
app-has-no-access-to-b47f12e7 = { $app } 無權存取此儲存庫。請在 GitHub 上新增，或選擇其他儲存庫。

# Access to GitHub is needed first. Use Open from GitHub to connect the repository again.
access-to-github-is-needed-77a430de = 需要先取得 GitHub 存取權限。請使用「從 GitHub 開啟」重新連接儲存庫。

# The browser blocked GitHub's window. Allow pop-ups for this page and try again.
the-browser-blocked-github-s-b3b4fd7c = 瀏覽器封鎖了 GitHub 視窗。請允許此頁面的彈出式視窗後再試一次。

# Signing in to GitHub does not work right now. Try again later.
signing-in-to-github-does-f105f9ad = 目前無法登入 GitHub。請稍後再試。

# GitHub can't be reached. Your work is saved here; try again when you are online.
github-can-t-be-reached-e3e18a31 = 無法連線 GitHub。您的工作已儲存在此處，連線後請再試一次。

# GitHub asks to wait a while before going on.
github-asks-to-wait-a-41b32f18 = GitHub 要求稍候再繼續。

# GitHub has newer commits. Pull them, then commit again.
github-has-newer-commits-pull-62153070 = GitHub 上有較新的提交。請先拉取，再重新提交。

# Commit or discard your changes first
commit-or-discard-your-changes-a69195a5 = 請先提交或捨棄變更

# This branch has commits that are not merged, so it stays.
this-branch-has-commits-that-a88163ee = 此分支有未合併的提交，因此保留。

# This changes files in .github/workflows. GitHub needs a permission for that which {app} never asks for. Do it on GitHub or with git.
this-changes-files-in-github-a0e34d6a = 這會變更 .github/workflows 中的檔案。GitHub 為此要求 { $app } 從不申請的權限。請在 GitHub 上或用 git 操作。

# GitHub does not take that name. There may be one like it already.
github-does-not-take-that-621ebd4f = GitHub 不接受此名稱，可能已有同名項目。

# Choose a side for each conflict first
choose-a-side-for-each-be5f1df6 = 請先為每個衝突選擇一方

# GitHub answered with error {status}. Try again later.
github-answered-with-error-status-d0f67778 = GitHub 回應錯誤 { $status }。請稍後再試。

# Changes
changes-7ec50eea = 變更

# Branches
branches-831f1b09 = 分支

# History
history-7d96597f = 歷史記錄

# Detached ({hash})
detached-hash-91cd8342 = 已分離 ({ $hash })

# Unborn branch
unborn-branch-414b4bab = 尚無提交的分支

# Fetch
fetch-533a3183 = 擷取

# Pull ({count} behind)
pull-count-behind-7181e91a = 拉取 (落後 { $count })

# Pull
pull-ea87109e = 拉取

# Push ({count} ahead)
push-count-ahead-a146d384 = 推送 (領先 { $count })

# Push
push-f0c9fffd = 推送

# Refresh
refresh-0815aad4 = 重新整理

# Add remote…
add-remote-73e67334 = 新增遠端…
"""
