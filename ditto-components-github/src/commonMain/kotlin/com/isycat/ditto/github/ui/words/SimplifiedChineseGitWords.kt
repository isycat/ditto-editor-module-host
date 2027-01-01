package com.isycat.ditto.github.ui.words

/** What the git panel and its dialogs say in simplified Chinese, as a Fluent file: each message under the English it says, named by its [toolkit.text.messageId]. */
internal const val SIMPLIFIED_CHINESE_GIT_WORDS: String = $$"""
# {count} days
count-days-2a7dbeef = { $count } 天

# yesterday
yesterday-63fe3327 = 昨天

# just now
just-now-a715ef0f = 刚刚

# {count} min
count-min-ec3dbac0 = { $count } 分钟

# {count} h
count-h-dee03e6c = { $count } 小时

# {day}, {time}
day-time-7a3b392c = { $day } { $time }

# today
today-420372be = 今天

# Git problem: {why}
git-problem-why-1c4eefb6 = Git 出现问题：{ $why }

# Enter a commit message first
enter-a-commit-message-first-55e4a6ee = 请先输入提交说明

# Stage at least one change before committing
stage-at-least-one-change-77e7eb15 = 提交前请至少暂存一项更改

# Enter a valid Git URL or HTTPS link
enter-a-valid-git-url-29f27c41 = 请输入有效的 Git 网址或 HTTPS 链接

# Project updated on disk, but could not be reloaded: {why}
project-updated-on-disk-but-41bf0029 = 项目已在磁盘上更新，但无法重新载入：{ $why }

# The branches are read from GitHub.
the-branches-are-read-from-aa1bf265 = 分支从 GitHub 读取。

# Filter branches…
filter-branches-2f7712cd = 筛选分支…

# New branch…
new-branch-b62cc807 = 新建分支…

# Local ({count})
local-count-f6fde8f2 = 本地 ({ $count })

# Branches ({count})
branches-count-2fa7c9a3 = 分支 ({ $count })

# Remote ({count})
remote-count-08fbdd55 = 远程 ({ $count })

# Tags ({count})
tags-count-4840c6ca = 标签 ({ $count })

# New tag…
new-tag-fb702485 = 新建标签…

# No tags yet
no-tags-yet-5ee1d055 = 还没有标签

# Switch
switch-d9f3d991 = 切换

# New branch from here
new-branch-from-here-010a5205 = 从此处新建分支

# Rename
rename-c80631f3 = 重命名

# Delete
delete-5797ea6a = 删除

# Checkout locally
checkout-locally-9b3a8f71 = 检出到本地

# Branch from tag
branch-from-tag-3c8205cf = 从标签新建分支

# Merge into {branch}
merge-into-branch-7b8bf031 = 合并到 { $branch }

# Conflicts ({count})
conflicts-count-61b41606 = 冲突 ({ $count })

# Abort merge
abort-merge-1d3cfe29 = 中止合并

# Abort revert
abort-revert-46cd09b5 = 中止还原

# Keep ours
keep-ours-62c1b37f = 保留我方

# Keep theirs
keep-theirs-27b77025 = 保留对方

# Staged ({count})
staged-count-fe2bb7ed = 已暂存 ({ $count })

# Unstage all
unstage-all-7872b607 = 全部取消暂存

# Unstage
unstage-369eb574 = 取消暂存

# Changes ({count})
changes-count-53656e94 = 更改 ({ $count })

# Stage all
stage-all-948c78f2 = 全部暂存

# Discard
discard-1e706c21 = 放弃

# Stage
stage-2e160bcd = 暂存

# Commit
commit-7960de1c = 提交

# Commit ({count})
commit-count-4290404e = 提交 ({ $count })

# Unsaved edits in open document
unsaved-edits-in-open-document-5992d042 = 打开的文档中有未保存的编辑

# Save
save-4d2d5d68 = 保存

# Save & commit
save-commit-0f6adcfb = 保存并提交

# Nothing to commit
nothing-to-commit-d4404fa0 = 没有可提交的内容

# Loading diff…
loading-diff-c4eac624 = 正在载入差异…

# Nothing to show here
nothing-to-show-here-e5d6d29e = 这里没有可显示的内容

# Ours
ours-00e5729e = 我方

# Theirs
theirs-79baa09c = 对方

# Commit message…
commit-message-08a9a36f = 提交说明…

# Modified
modified-dd13a6b2 = 已修改

# Added
added-b35c3185 = 已添加

# Deleted
deleted-f225740a = 已删除

# Renamed
renamed-78c010b5 = 已重命名

# Untracked
untracked-58917de0 = 未跟踪

# Conflict
conflict-77d3e0ef = 冲突

# Unsaved or uncommitted changes
unsaved-or-uncommitted-changes-953995bc = 未保存或未提交的更改

# Save & switch
save-switch-db66b936 = 保存并切换

# Discard & switch
discard-switch-f60128e9 = 放弃并切换

# Stash & switch
stash-switch-2e3229ac = 贮藏并切换

# Your open project has unsaved or uncommitted changes. Choose what to do before switching.
your-open-project-has-unsaved-22839b72 = 打开的项目有未保存或未提交的更改。切换前请选择如何处理。

# Switch to {branch}?
switch-to-branch-dc6d71b7 = 切换到 { $branch }？

# Delete branch {branch}?
delete-branch-branch-30815df7 = 删除分支 { $branch }？

# It is deleted on GitHub, for everyone. A branch with commits that are not merged stays.
it-is-deleted-on-github-245a64ea = 它会在 GitHub 上为所有人删除。含有未合并提交的分支会保留。

# Unmerged commits on this branch will be refused unless deleted separately.
unmerged-commits-on-this-branch-2faebdff = 含有未合并提交的分支不会被删除。

# Delete tag {tag}?
delete-tag-tag-5ec281a1 = 删除标签 { $tag }？

# It is deleted on GitHub, for everyone. The commit it names stays.
it-is-deleted-on-github-39673230 = 它会在 GitHub 上为所有人删除。它所指的提交会保留。

# The commit it names stays.
the-commit-it-names-stays-2e7c056e = 它所指的提交会保留。

# Discard changes
discard-changes-690c678c = 放弃更改

# Uncommitted edits to this file will be lost.
uncommitted-edits-to-this-file-d9eec0b5 = 此文件未提交的编辑将丢失。

# Discard changes to {item}?
discard-changes-to-item-b0536a37 = 放弃对 { $item } 的更改？

# Revert commit
revert-commit-a8eb4900 = 还原提交

# Revert
revert-a5822da3 = 还原

# Creates a new commit undoing the changes from this commit.
creates-a-new-commit-undoing-7163de21 = 创建一个新提交，撤销此提交的更改。

# Revert {hash} ({subject})?
revert-hash-subject-9c7aa76d = 还原 { $hash } ({ $subject })？

# New branch
new-branch-8982d81b = 新建分支

# Create
create-990de47d = 创建

# Branch name
branch-name-636eca9c = 分支名称

# Enter a valid branch name without spaces
enter-a-valid-branch-name-72396fda = 请输入不含空格的有效分支名称

# Based on
based-on-227ae265 = 基于

# Rename branch
rename-branch-efabf171 = 重命名分支

# New tag
new-tag-d0a550a1 = 新建标签

# Tag {target}
tag-target-981be18e = 为 { $target } 添加标签

# Tag name
tag-name-e96325c2 = 标签名称

# Enter a valid tag name without spaces
enter-a-valid-tag-name-07e58d9a = 请输入不含空格的有效标签名称

# Remote
remote-0da0f373 = 远程

# Save remote
save-remote-059e4c6e = 保存远程

# Remote URL
remote-url-631e16fa = 远程网址

# https://github.com/user/project or git@host:user/project.git
https-github-com-user-project-2012adc4 = https://github.com/user/project 或 git@host:user/project.git

# In Git panel
in-git-panel-d276d12c = 在 Git 面板中

# when a Git project is open
when-a-git-project-is-99cba23b = 打开 Git 项目时

# Git: Commit
git-commit-b52b3a60 = Git: 提交

# Open Git changes to commit staged edits
open-git-changes-to-commit-90c11d9d = 打开 Git 更改以提交已暂存的编辑

# Git: Switch branch
git-switch-branch-f182ab2f = Git: 切换分支

# Open Git branches to switch branches
open-git-branches-to-switch-6ba96910 = 打开 Git 分支以切换分支

# Git: New branch
git-new-branch-f9e9b8ef = Git: 新建分支

# Create a new Git branch from HEAD
create-a-new-git-branch-8eab2092 = 从 HEAD 创建新的 Git 分支

# Git: Fetch
git-fetch-da8250b7 = Git: 获取

# Fetch updates from the remote
fetch-updates-from-the-remote-2560942a = 从远程获取更新

# Git: Pull
git-pull-716ec8ea = Git: 拉取

# Pull updates from the remote
pull-updates-from-the-remote-d055cf27 = 从远程拉取更新

# Git: Push
git-push-6f4e7219 = Git: 推送

# Push commits to the remote
push-commits-to-the-remote-30187c8b = 将提交推送到远程

# Git: Refresh
git-refresh-421cdf08 = Git: 刷新

# Refresh Git status, branches and log
refresh-git-status-branches-and-a4737fe9 = 刷新 Git 状态、分支和历史记录

# Git: Toggle panel
git-toggle-panel-be853213 = Git: 切换面板

# Fold or unfold the Git panel
fold-or-unfold-the-git-52a9ae18 = 折叠或展开 Git 面板

# Git
git-b6b5540b = Git

# The history is read from GitHub.
the-history-is-read-from-cebc8003 = 历史记录从 GitHub 读取。

# No commits yet
no-commits-yet-5e49bf52 = 还没有提交

# Load more
load-more-2b7b053e = 载入更多

# Continue on GitHub
continue-on-github-967daa5c = 前往 GitHub 继续

# Branch here
branch-here-2af8fc19 = 在此新建分支

# Tag…
tag-4befbd0f = 标签…

# Copy hash
copy-hash-0efb1aac = 复制哈希

# Copied {hash}
copied-hash-0530bc03 = 已复制 { $hash }

# Loading…
loading-2e7e4ae3 = 正在载入…

# Changed items ({count})
changed-items-count-4d5fe8ad = 更改的项目 ({ $count })

# Enter a valid directory name
enter-a-valid-directory-name-044835fa = 请输入有效的目录名

# A project is there already. Choose another directory.
a-project-is-there-already-5794e32c = 那里已有项目。请选择其他目录。

# {repository} has no {app} project yet. Open a document and use Connect repository to put it there.
repository-has-no-app-project-433858a1 = { $repository } 中还没有 { $app } 项目。请打开文档并使用“连接仓库”将其放入。

# Which repository may {app} use?
which-repository-may-app-use-d6636370 = { $app } 可以使用哪个仓库？

# Which repository?
which-repository-150a52eb = 哪个仓库？

# Which project in {repository}?
which-project-in-repository-cb66fae3 = { $repository } 中的哪个项目？

# Where in {repository}?
where-in-repository-c5dec6ce = 放在 { $repository } 的哪里？

# GitHub first asks if {app} may act for you, then you tick the repositories. {app} can read and push to every repository you tick, and no other. It never gets admin access.
github-first-asks-if-app-e412c302 = GitHub 会先询问是否允许 { $app } 代表你操作，然后由你勾选仓库。{ $app } 只能读取和推送你勾选的仓库，不能访问其他仓库，也绝不会获得管理员权限。

# I have chosen
i-have-chosen-3d4b2998 = 我已选择

# Choose the repository on GitHub's page, then come back here.
choose-the-repository-on-github-65d17f92 = 请在 GitHub 页面上选择仓库，然后返回此处。

# Open
open-538b10e9 = 打开…

# The document is saved there as a project. It is on GitHub once you commit it in the Git panel.
the-document-is-saved-there-13a5eafb = 文档会作为项目保存在那里。在 Git 面板中提交后即出现在 GitHub 上。

# Directory
directory-94226a28 = 目录

# Top of the repository
top-of-the-repository-77ec317e = 仓库顶层

# Choose on GitHub
choose-on-github-07ad6fe0 = 在 GitHub 上选择

# On GitHub, pick "Only select repositories" and choose the one your project is in or goes into.
on-github-pick-only-select-1f6bd8df = 在 GitHub 上选择“Only select repositories”，然后选择项目所在或要放入的仓库。

# {app} has no repository yet
app-has-no-repository-yet-bd57b8ef = { $app } 还没有仓库

# Connect
connect-db89a899 = 连接

# Add another…
add-another-d60d9da3 = 添加其他仓库…

# Waiting for GitHub…
waiting-for-github-9163a29c = 正在等待 GitHub…

# Ask GitHub for access to {repository}?
ask-github-for-access-to-f01b2124 = 向 GitHub 请求访问 { $repository }？

# {app} is not signed in to GitHub any more. Your work is saved here meanwhile.
app-is-not-signed-in-655ab232 = { $app } 已不再登录 GitHub。你的工作已保存在这里。

# Disconnect {repository}?
disconnect-repository-1b6c5d22 = 断开 { $repository }？

# Disconnect
disconnect-da84790b = 断开

# Permissions on GitHub
permissions-on-github-e32e3c23 = GitHub 上的权限

# Changes not committed: {count}. They will not be on GitHub.
changes-not-committed-count-they-42f1daba = 未提交的更改：{ $count }。它们不会出现在 GitHub 上。

# The files on GitHub stay. {app} forgets its copy here and its access. What is open stays open, unsaved until you save it somewhere.
the-files-on-github-stay-98fdb1dd = GitHub 上的文件会保留。{ $app } 会忘记此处的副本和访问权限。已打开的内容保持打开，在您保存到别处之前处于未保存状态。

# {repository} is disconnected here. GitHub could not be reached, so it was not told.
repository-is-disconnected-here-github-ebac8ca6 = { $repository } 已在这里断开连接。无法连接 GitHub，因此尚未通知它。

# Open from GitHub…
open-from-github-54b9b19c = 从 GitHub 打开…

# Connect repository…
connect-repository-85c124bb = 连接仓库…

# Disconnect repository…
disconnect-repository-88d37a55 = 断开仓库…

# Save as
save-as-05e6edd8 = 另存为

# Project on GitHub…
project-on-github-6c1f0988 = GitHub 上的项目…

# GitHub gave no access: it was declined on its page.
github-gave-no-access-it-0925d040 = 访问已在 GitHub 页面上被拒绝。

# GitHub's answer came too late. Try again.
github-s-answer-came-too-92fa6a35 = GitHub 的响应来得太晚。请重试。

# {app} has no access to this repository. Add it on GitHub, or pick another.
app-has-no-access-to-b47f12e7 = { $app } 无权访问此仓库。请在 GitHub 上添加，或选择其他仓库。

# Access to GitHub is needed first. Use Open from GitHub to connect the repository again.
access-to-github-is-needed-77a430de = 需要先获得 GitHub 访问权限。请使用“从 GitHub 打开”重新连接仓库。

# The browser blocked GitHub's window. Allow pop-ups for this page and try again.
the-browser-blocked-github-s-b3b4fd7c = 浏览器阻止了 GitHub 窗口。请允许此页面弹出窗口后重试。

# Signing in to GitHub does not work right now. Try again later.
signing-in-to-github-does-f105f9ad = 目前无法登录 GitHub。请稍后重试。

# GitHub can't be reached. Your work is saved here; try again when you are online.
github-can-t-be-reached-e3e18a31 = 无法连接 GitHub。您的工作已保存在此处，联网后请重试。

# GitHub asks to wait a while before going on.
github-asks-to-wait-a-41b32f18 = GitHub 要求稍等片刻再继续。

# GitHub has newer commits. Pull them, then commit again.
github-has-newer-commits-pull-62153070 = GitHub 上有更新的提交。请先拉取，再重新提交。

# Commit or discard your changes first
commit-or-discard-your-changes-a69195a5 = 请先提交或放弃更改

# This branch has commits that are not merged, so it stays.
this-branch-has-commits-that-a88163ee = 此分支有未合并的提交，因此保留。

# This changes files in .github/workflows. GitHub needs a permission for that which {app} never asks for. Do it on GitHub or with git.
this-changes-files-in-github-a0e34d6a = 这会更改 .github/workflows 中的文件。GitHub 为此要求 { $app } 从不申请的权限。请在 GitHub 上或用 git 操作。

# GitHub does not take that name. There may be one like it already.
github-does-not-take-that-621ebd4f = GitHub 不接受此名称，可能已存在同名项。

# Choose a side for each conflict first
choose-a-side-for-each-be5f1df6 = 请先为每个冲突选择一方

# GitHub answered with error {status}. Try again later.
github-answered-with-error-status-d0f67778 = GitHub 返回错误 { $status }。请稍后重试。

# Changes
changes-7ec50eea = 更改

# Branches
branches-831f1b09 = 分支

# History
history-7d96597f = 历史记录

# Detached ({hash})
detached-hash-91cd8342 = 已分离 ({ $hash })

# Unborn branch
unborn-branch-414b4bab = 尚无提交的分支

# Fetch
fetch-533a3183 = 获取

# Pull ({count} behind)
pull-count-behind-7181e91a = 拉取 (落后 { $count })

# Pull
pull-ea87109e = 拉取

# Push ({count} ahead)
push-count-ahead-a146d384 = 推送 (领先 { $count })

# Push
push-f0c9fffd = 推送

# Refresh
refresh-0815aad4 = 刷新

# Add remote…
add-remote-73e67334 = 添加远程…
"""
