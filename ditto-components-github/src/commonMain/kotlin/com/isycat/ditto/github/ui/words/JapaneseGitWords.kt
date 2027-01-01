package com.isycat.ditto.github.ui.words

/** What the git panel and its dialogs say in Japanese, as a Fluent file: each message under the English it says, named by its [toolkit.text.messageId]. */
internal const val JAPANESE_GIT_WORDS: String = $$"""
# {count} days
count-days-2a7dbeef = { $count } 日

# yesterday
yesterday-63fe3327 = 昨日

# just now
just-now-a715ef0f = たった今

# {count} min
count-min-ec3dbac0 = { $count } 分

# {count} h
count-h-dee03e6c = { $count } 時間

# {day}, {time}
day-time-7a3b392c = { $day } { $time }

# today
today-420372be = 今日

# Git problem: {why}
git-problem-why-1c4eefb6 = Gitの問題: { $why }

# Enter a commit message first
enter-a-commit-message-first-55e4a6ee = 先にコミットメッセージを入力してください

# Stage at least one change before committing
stage-at-least-one-change-77e7eb15 = コミットする前に変更を1つ以上ステージしてください

# Enter a valid Git URL or HTTPS link
enter-a-valid-git-url-29f27c41 = 有効なGitのURLまたはHTTPSリンクを入力してください

# Project updated on disk, but could not be reloaded: {why}
project-updated-on-disk-but-41bf0029 = プロジェクトはディスク上で更新されましたが、再読み込みできませんでした: { $why }

# The branches are read from GitHub.
the-branches-are-read-from-aa1bf265 = ブランチはGitHubから読み込まれます。

# Filter branches…
filter-branches-2f7712cd = ブランチを絞り込む…

# New branch…
new-branch-b62cc807 = 新しいブランチ…

# Local ({count})
local-count-f6fde8f2 = ローカル ({ $count })

# Branches ({count})
branches-count-2fa7c9a3 = ブランチ ({ $count })

# Remote ({count})
remote-count-08fbdd55 = リモート ({ $count })

# Tags ({count})
tags-count-4840c6ca = タグ ({ $count })

# New tag…
new-tag-fb702485 = 新しいタグ…

# No tags yet
no-tags-yet-5ee1d055 = タグはまだありません

# Switch
switch-d9f3d991 = 切り替え

# New branch from here
new-branch-from-here-010a5205 = ここから新しいブランチ

# Rename
rename-c80631f3 = 名前を変更

# Delete
delete-5797ea6a = 削除

# Checkout locally
checkout-locally-9b3a8f71 = ローカルにチェックアウト

# Branch from tag
branch-from-tag-3c8205cf = タグからブランチ

# Merge into {branch}
merge-into-branch-7b8bf031 = { $branch } にマージ

# Conflicts ({count})
conflicts-count-61b41606 = 競合 ({ $count })

# Abort merge
abort-merge-1d3cfe29 = マージを中止

# Abort revert
abort-revert-46cd09b5 = リバートを中止

# Keep ours
keep-ours-62c1b37f = こちらを残す

# Keep theirs
keep-theirs-27b77025 = 相手側を残す

# Staged ({count})
staged-count-fe2bb7ed = ステージ済み ({ $count })

# Unstage all
unstage-all-7872b607 = すべてステージ解除

# Unstage
unstage-369eb574 = ステージ解除

# Changes ({count})
changes-count-53656e94 = 変更 ({ $count })

# Stage all
stage-all-948c78f2 = すべてステージ

# Discard
discard-1e706c21 = 破棄

# Stage
stage-2e160bcd = ステージ

# Commit
commit-7960de1c = コミット

# Commit ({count})
commit-count-4290404e = コミット ({ $count })

# Unsaved edits in open document
unsaved-edits-in-open-document-5992d042 = 開いているドキュメントに未保存の編集があります

# Save
save-4d2d5d68 = 保存

# Save & commit
save-commit-0f6adcfb = 保存してコミット

# Nothing to commit
nothing-to-commit-d4404fa0 = コミットするものはありません

# Loading diff…
loading-diff-c4eac624 = 差分を読み込み中…

# Nothing to show here
nothing-to-show-here-e5d6d29e = 表示するものはありません

# Ours
ours-00e5729e = こちら

# Theirs
theirs-79baa09c = 相手側

# Commit message…
commit-message-08a9a36f = コミットメッセージ…

# Modified
modified-dd13a6b2 = 変更

# Added
added-b35c3185 = 追加

# Deleted
deleted-f225740a = 削除済み

# Renamed
renamed-78c010b5 = 名前変更

# Untracked
untracked-58917de0 = 未追跡

# Conflict
conflict-77d3e0ef = 競合

# Unsaved or uncommitted changes
unsaved-or-uncommitted-changes-953995bc = 未保存または未コミットの変更

# Save & switch
save-switch-db66b936 = 保存して切り替え

# Discard & switch
discard-switch-f60128e9 = 破棄して切り替え

# Stash & switch
stash-switch-2e3229ac = スタッシュして切り替え

# Your open project has unsaved or uncommitted changes. Choose what to do before switching.
your-open-project-has-unsaved-22839b72 = 開いているプロジェクトに未保存または未コミットの変更があります。切り替える前にどうするか選んでください。

# Switch to {branch}?
switch-to-branch-dc6d71b7 = { $branch } に切り替えますか?

# Delete branch {branch}?
delete-branch-branch-30815df7 = ブランチ { $branch } を削除しますか?

# It is deleted on GitHub, for everyone. A branch with commits that are not merged stays.
it-is-deleted-on-github-245a64ea = GitHub上で全員に対して削除されます。マージされていないコミットがあるブランチは残ります。

# Unmerged commits on this branch will be refused unless deleted separately.
unmerged-commits-on-this-branch-2faebdff = マージされていないコミットがあるブランチは削除されません。

# Delete tag {tag}?
delete-tag-tag-5ec281a1 = タグ { $tag } を削除しますか?

# It is deleted on GitHub, for everyone. The commit it names stays.
it-is-deleted-on-github-39673230 = GitHub上で全員に対して削除されます。タグが指すコミットは残ります。

# The commit it names stays.
the-commit-it-names-stays-2e7c056e = タグが指すコミットは残ります。

# Discard changes
discard-changes-690c678c = 変更を破棄

# Uncommitted edits to this file will be lost.
uncommitted-edits-to-this-file-d9eec0b5 = このファイルのコミットされていない編集は失われます。

# Discard changes to {item}?
discard-changes-to-item-b0536a37 = { $item } の変更を破棄しますか?

# Revert commit
revert-commit-a8eb4900 = コミットをリバート

# Revert
revert-a5822da3 = リバート

# Creates a new commit undoing the changes from this commit.
creates-a-new-commit-undoing-7163de21 = このコミットの変更を取り消す新しいコミットを作成します。

# Revert {hash} ({subject})?
revert-hash-subject-9c7aa76d = { $hash } ({ $subject }) をリバートしますか?

# New branch
new-branch-8982d81b = 新しいブランチ

# Create
create-990de47d = 作成

# Branch name
branch-name-636eca9c = ブランチ名

# Enter a valid branch name without spaces
enter-a-valid-branch-name-72396fda = 空白を含まない有効なブランチ名を入力してください

# Based on
based-on-227ae265 = 元

# Rename branch
rename-branch-efabf171 = ブランチ名を変更

# New tag
new-tag-d0a550a1 = 新しいタグ

# Tag {target}
tag-target-981be18e = { $target } にタグを付ける

# Tag name
tag-name-e96325c2 = タグ名

# Enter a valid tag name without spaces
enter-a-valid-tag-name-07e58d9a = 空白を含まない有効なタグ名を入力してください

# Remote
remote-0da0f373 = リモート

# Save remote
save-remote-059e4c6e = リモートを保存

# Remote URL
remote-url-631e16fa = リモートURL

# https://github.com/user/project or git@host:user/project.git
https-github-com-user-project-2012adc4 = https://github.com/user/project または git@host:user/project.git

# In Git panel
in-git-panel-d276d12c = Gitパネル内

# when a Git project is open
when-a-git-project-is-99cba23b = Gitプロジェクトが開いているとき

# Git: Commit
git-commit-b52b3a60 = Git: コミット

# Open Git changes to commit staged edits
open-git-changes-to-commit-90c11d9d = Gitの変更を開いてステージ済みの編集をコミット

# Git: Switch branch
git-switch-branch-f182ab2f = Git: ブランチを切り替え

# Open Git branches to switch branches
open-git-branches-to-switch-6ba96910 = Gitのブランチを開いて切り替える

# Git: New branch
git-new-branch-f9e9b8ef = Git: 新しいブランチ

# Create a new Git branch from HEAD
create-a-new-git-branch-8eab2092 = HEADから新しいGitブランチを作成

# Git: Fetch
git-fetch-da8250b7 = Git: フェッチ

# Fetch updates from the remote
fetch-updates-from-the-remote-2560942a = リモートから更新をフェッチ

# Git: Pull
git-pull-716ec8ea = Git: プル

# Pull updates from the remote
pull-updates-from-the-remote-d055cf27 = リモートから更新をプル

# Git: Push
git-push-6f4e7219 = Git: プッシュ

# Push commits to the remote
push-commits-to-the-remote-30187c8b = コミットをリモートにプッシュ

# Git: Refresh
git-refresh-421cdf08 = Git: 更新

# Refresh Git status, branches and log
refresh-git-status-branches-and-a4737fe9 = Gitの状態、ブランチ、履歴を更新

# Git: Toggle panel
git-toggle-panel-be853213 = Git: パネルの表示を切り替え

# Fold or unfold the Git panel
fold-or-unfold-the-git-52a9ae18 = Gitパネルを折りたたむ、または開く

# Git
git-b6b5540b = Git

# The history is read from GitHub.
the-history-is-read-from-cebc8003 = 履歴はGitHubから読み込まれます。

# No commits yet
no-commits-yet-5e49bf52 = コミットはまだありません

# Load more
load-more-2b7b053e = さらに読み込む

# Continue on GitHub
continue-on-github-967daa5c = GitHubで続ける

# Branch here
branch-here-2af8fc19 = ここからブランチ

# Tag…
tag-4befbd0f = タグ…

# Copy hash
copy-hash-0efb1aac = ハッシュをコピー

# Copied {hash}
copied-hash-0530bc03 = { $hash } をコピーしました

# Loading…
loading-2e7e4ae3 = 読み込み中…

# Changed items ({count})
changed-items-count-4d5fe8ad = 変更された項目 ({ $count })

# Enter a valid directory name
enter-a-valid-directory-name-044835fa = 有効なディレクトリ名を入力してください

# A project is there already. Choose another directory.
a-project-is-there-already-5794e32c = そこにはすでにプロジェクトがあります。別のディレクトリを選んでください。

# {repository} has no {app} project yet. Open a document and use Connect repository to put it there.
repository-has-no-app-project-433858a1 = { $repository } にはまだ{ $app }プロジェクトがありません。ドキュメントを開き、「リポジトリを接続」で保存してください。

# Which repository may {app} use?
which-repository-may-app-use-d6636370 = { $app }が使用できるリポジトリは？

# Which repository?
which-repository-150a52eb = どのリポジトリですか？

# Which project in {repository}?
which-project-in-repository-cb66fae3 = { $repository } のどのプロジェクトですか？

# Where in {repository}?
where-in-repository-c5dec6ce = { $repository } のどこに保存しますか？

# GitHub first asks if {app} may act for you, then you tick the repositories. {app} can read and push to every repository you tick, and no other. It never gets admin access.
github-first-asks-if-app-e412c302 = GitHub はまず { $app } があなたに代わって操作してよいかを尋ね、次にリポジトリにチェックを入れます。{ $app } が読み取りとプッシュをできるのは、チェックを入れたリポジトリだけです。管理者権限は持ちません。

# I have chosen
i-have-chosen-3d4b2998 = 選択しました

# Choose the repository on GitHub's page, then come back here.
choose-the-repository-on-github-65d17f92 = GitHubのページでリポジトリを選択してから、ここに戻ってください。

# Open
open-538b10e9 = 開く…

# The document is saved there as a project. It is on GitHub once you commit it in the Git panel.
the-document-is-saved-there-13a5eafb = ドキュメントはプロジェクトとして保存されます。GitパネルでコミットするとGitHubに反映されます。

# Directory
directory-94226a28 = ディレクトリ

# Top of the repository
top-of-the-repository-77ec317e = リポジトリの最上位

# Choose on GitHub
choose-on-github-07ad6fe0 = GitHubで選択

# On GitHub, pick "Only select repositories" and choose the one your project is in or goes into.
on-github-pick-only-select-1f6bd8df = GitHubで「Only select repositories」を選び、プロジェクトがある、または入れるリポジトリを選択してください。

# {app} has no repository yet
app-has-no-repository-yet-bd57b8ef = { $app }にはまだリポジトリがありません

# Connect
connect-db89a899 = 接続

# Add another…
add-another-d60d9da3 = 別のものを追加…

# Waiting for GitHub…
waiting-for-github-9163a29c = GitHubを待っています…

# Ask GitHub for access to {repository}?
ask-github-for-access-to-f01b2124 = { $repository } へのアクセスをGitHubに求めますか？

# {app} is not signed in to GitHub any more. Your work is saved here meanwhile.
app-is-not-signed-in-655ab232 = { $app } は GitHub からサインアウトしています。作業内容はここに保存されています。

# Disconnect {repository}?
disconnect-repository-1b6c5d22 = { $repository } の接続を解除しますか？

# Disconnect
disconnect-da84790b = 接続を解除

# Permissions on GitHub
permissions-on-github-e32e3c23 = GitHubでの権限

# Changes not committed: {count}. They will not be on GitHub.
changes-not-committed-count-they-42f1daba = コミットされていない変更: { $count }。GitHubには残りません。

# The files on GitHub stay. {app} forgets its copy here and its access. What is open stays open, unsaved until you save it somewhere.
the-files-on-github-stay-98fdb1dd = GitHub上のファイルは残ります。{ $app }はここにあるコピーとアクセス権を破棄します。開いているものは開いたままで、どこかに保存するまで未保存です。

# {repository} is disconnected here. GitHub could not be reached, so it was not told.
repository-is-disconnected-here-github-ebac8ca6 = { $repository } との接続をここで解除しました。GitHub に接続できなかったため、GitHub には伝わっていません。

# Open from GitHub…
open-from-github-54b9b19c = GitHubから開く…

# Connect repository…
connect-repository-85c124bb = リポジトリを接続…

# Disconnect repository…
disconnect-repository-88d37a55 = リポジトリの接続を解除…

# Save as
save-as-05e6edd8 = 名前を付けて保存

# Project on GitHub…
project-on-github-6c1f0988 = GitHub 上のプロジェクト…

# GitHub gave no access: it was declined on its page.
github-gave-no-access-it-0925d040 = GitHubのページで拒否されたため、アクセスできません。

# GitHub's answer came too late. Try again.
github-s-answer-came-too-92fa6a35 = GitHubの応答が遅すぎました。もう一度お試しください。

# {app} has no access to this repository. Add it on GitHub, or pick another.
app-has-no-access-to-b47f12e7 = { $app }はこのリポジトリにアクセスできません。GitHubで追加するか、別のものを選んでください。

# Access to GitHub is needed first. Use Open from GitHub to connect the repository again.
access-to-github-is-needed-77a430de = 先にGitHubへのアクセスが必要です。「GitHubから開く」でリポジトリを接続し直してください。

# The browser blocked GitHub's window. Allow pop-ups for this page and try again.
the-browser-blocked-github-s-b3b4fd7c = ブラウザーがGitHubのウィンドウをブロックしました。このページのポップアップを許可して、もう一度お試しください。

# Signing in to GitHub does not work right now. Try again later.
signing-in-to-github-does-f105f9ad = 現在GitHubにサインインできません。後でもう一度お試しください。

# GitHub can't be reached. Your work is saved here; try again when you are online.
github-can-t-be-reached-e3e18a31 = GitHubに接続できません。作業はここに保存されています。オンラインになったらもう一度お試しください。

# GitHub asks to wait a while before going on.
github-asks-to-wait-a-41b32f18 = GitHubからしばらく待つよう求められています。

# GitHub has newer commits. Pull them, then commit again.
github-has-newer-commits-pull-62153070 = GitHubに新しいコミットがあります。プルしてからもう一度コミットしてください。

# Commit or discard your changes first
commit-or-discard-your-changes-a69195a5 = 先に変更をコミットするか破棄してください

# This branch has commits that are not merged, so it stays.
this-branch-has-commits-that-a88163ee = マージされていないコミットがあるため、このブランチは残ります。

# This changes files in .github/workflows. GitHub needs a permission for that which {app} never asks for. Do it on GitHub or with git.
this-changes-files-in-github-a0e34d6a = .github/workflows のファイルが変更されます。これには { $app } が求めることのない権限がGitHubで必要です。GitHub上かgitで行ってください。

# GitHub does not take that name. There may be one like it already.
github-does-not-take-that-621ebd4f = GitHubはこの名前を受け付けません。すでに使われている可能性があります。

# Choose a side for each conflict first
choose-a-side-for-each-be5f1df6 = 先に各競合でどちらを残すか選んでください

# GitHub answered with error {status}. Try again later.
github-answered-with-error-status-d0f67778 = GitHubがエラー { $status } を返しました。後でもう一度お試しください。

# Changes
changes-7ec50eea = 変更

# Branches
branches-831f1b09 = ブランチ

# History
history-7d96597f = 履歴

# Detached ({hash})
detached-hash-91cd8342 = 切り離し状態 ({ $hash })

# Unborn branch
unborn-branch-414b4bab = コミットのないブランチ

# Fetch
fetch-533a3183 = フェッチ

# Pull ({count} behind)
pull-count-behind-7181e91a = プル ({ $count } 遅れ)

# Pull
pull-ea87109e = プル

# Push ({count} ahead)
push-count-ahead-a146d384 = プッシュ ({ $count } 先行)

# Push
push-f0c9fffd = プッシュ

# Refresh
refresh-0815aad4 = 更新

# Add remote…
add-remote-73e67334 = リモートを追加…
"""
