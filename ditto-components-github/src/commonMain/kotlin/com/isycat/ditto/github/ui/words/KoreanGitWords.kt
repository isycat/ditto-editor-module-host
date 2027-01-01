package com.isycat.ditto.github.ui.words

/** What the git panel and its dialogs say in Korean, as a Fluent file: each message under the English it says, named by its [toolkit.text.messageId]. */
internal const val KOREAN_GIT_WORDS: String = $$"""
# {count} days
count-days-2a7dbeef = { $count }일

# yesterday
yesterday-63fe3327 = 어제

# just now
just-now-a715ef0f = 방금

# {count} min
count-min-ec3dbac0 = { $count }분

# {count} h
count-h-dee03e6c = { $count }시간

# {day}, {time}
day-time-7a3b392c = { $day } { $time }

# today
today-420372be = 오늘

# Git problem: {why}
git-problem-why-1c4eefb6 = Git 문제: { $why }

# Enter a commit message first
enter-a-commit-message-first-55e4a6ee = 먼저 커밋 메시지를 입력하세요

# Stage at least one change before committing
stage-at-least-one-change-77e7eb15 = 커밋하기 전에 변경 사항을 하나 이상 스테이징하세요

# Enter a valid Git URL or HTTPS link
enter-a-valid-git-url-29f27c41 = 올바른 Git URL 또는 HTTPS 링크를 입력하세요

# Project updated on disk, but could not be reloaded: {why}
project-updated-on-disk-but-41bf0029 = 프로젝트가 디스크에서 업데이트되었지만 다시 불러올 수 없습니다: { $why }

# The branches are read from GitHub.
the-branches-are-read-from-aa1bf265 = 브랜치는 GitHub에서 읽습니다.

# Filter branches…
filter-branches-2f7712cd = 브랜치 필터…

# New branch…
new-branch-b62cc807 = 새 브랜치…

# Local ({count})
local-count-f6fde8f2 = 로컬 ({ $count })

# Branches ({count})
branches-count-2fa7c9a3 = 브랜치 ({ $count })

# Remote ({count})
remote-count-08fbdd55 = 원격 ({ $count })

# Tags ({count})
tags-count-4840c6ca = 태그 ({ $count })

# New tag…
new-tag-fb702485 = 새 태그…

# No tags yet
no-tags-yet-5ee1d055 = 아직 태그가 없습니다

# Switch
switch-d9f3d991 = 전환

# New branch from here
new-branch-from-here-010a5205 = 여기서 새 브랜치

# Rename
rename-c80631f3 = 이름 바꾸기

# Delete
delete-5797ea6a = 삭제

# Checkout locally
checkout-locally-9b3a8f71 = 로컬로 체크아웃

# Branch from tag
branch-from-tag-3c8205cf = 태그에서 브랜치

# Merge into {branch}
merge-into-branch-7b8bf031 = { $branch }에 병합

# Conflicts ({count})
conflicts-count-61b41606 = 충돌 ({ $count })

# Abort merge
abort-merge-1d3cfe29 = 병합 중단

# Abort revert
abort-revert-46cd09b5 = 되돌리기 중단

# Keep ours
keep-ours-62c1b37f = 우리 쪽 유지

# Keep theirs
keep-theirs-27b77025 = 상대 쪽 유지

# Staged ({count})
staged-count-fe2bb7ed = 스테이징됨 ({ $count })

# Unstage all
unstage-all-7872b607 = 모두 스테이징 취소

# Unstage
unstage-369eb574 = 스테이징 취소

# Changes ({count})
changes-count-53656e94 = 변경 사항 ({ $count })

# Stage all
stage-all-948c78f2 = 모두 스테이징

# Discard
discard-1e706c21 = 버리기

# Stage
stage-2e160bcd = 스테이징

# Commit
commit-7960de1c = 커밋

# Commit ({count})
commit-count-4290404e = 커밋 ({ $count })

# Unsaved edits in open document
unsaved-edits-in-open-document-5992d042 = 열린 문서에 저장되지 않은 편집이 있습니다

# Save
save-4d2d5d68 = 저장

# Save & commit
save-commit-0f6adcfb = 저장 후 커밋

# Nothing to commit
nothing-to-commit-d4404fa0 = 커밋할 것이 없습니다

# Loading diff…
loading-diff-c4eac624 = 차이를 불러오는 중…

# Nothing to show here
nothing-to-show-here-e5d6d29e = 표시할 내용이 없습니다

# Ours
ours-00e5729e = 우리 쪽

# Theirs
theirs-79baa09c = 상대 쪽

# Commit message…
commit-message-08a9a36f = 커밋 메시지…

# Modified
modified-dd13a6b2 = 수정됨

# Added
added-b35c3185 = 추가됨

# Deleted
deleted-f225740a = 삭제됨

# Renamed
renamed-78c010b5 = 이름 변경됨

# Untracked
untracked-58917de0 = 추적 안 됨

# Conflict
conflict-77d3e0ef = 충돌

# Unsaved or uncommitted changes
unsaved-or-uncommitted-changes-953995bc = 저장되지 않았거나 커밋되지 않은 변경 사항

# Save & switch
save-switch-db66b936 = 저장 후 전환

# Discard & switch
discard-switch-f60128e9 = 버리고 전환

# Stash & switch
stash-switch-2e3229ac = 스태시 후 전환

# Your open project has unsaved or uncommitted changes. Choose what to do before switching.
your-open-project-has-unsaved-22839b72 = 열린 프로젝트에 저장되지 않았거나 커밋되지 않은 변경 사항이 있습니다. 전환하기 전에 어떻게 할지 선택하세요.

# Switch to {branch}?
switch-to-branch-dc6d71b7 = { $branch }(으)로 전환할까요?

# Delete branch {branch}?
delete-branch-branch-30815df7 = 브랜치 { $branch }을(를) 삭제할까요?

# It is deleted on GitHub, for everyone. A branch with commits that are not merged stays.
it-is-deleted-on-github-245a64ea = GitHub에서 모두에게 삭제됩니다. 병합되지 않은 커밋이 있는 브랜치는 남습니다.

# Unmerged commits on this branch will be refused unless deleted separately.
unmerged-commits-on-this-branch-2faebdff = 병합되지 않은 커밋이 있는 브랜치는 삭제되지 않습니다.

# Delete tag {tag}?
delete-tag-tag-5ec281a1 = 태그 { $tag }을(를) 삭제할까요?

# It is deleted on GitHub, for everyone. The commit it names stays.
it-is-deleted-on-github-39673230 = GitHub에서 모두에게 삭제됩니다. 태그가 가리키는 커밋은 남습니다.

# The commit it names stays.
the-commit-it-names-stays-2e7c056e = 태그가 가리키는 커밋은 남습니다.

# Discard changes
discard-changes-690c678c = 변경 사항 버리기

# Uncommitted edits to this file will be lost.
uncommitted-edits-to-this-file-d9eec0b5 = 이 파일의 커밋되지 않은 편집이 사라집니다.

# Discard changes to {item}?
discard-changes-to-item-b0536a37 = { $item }의 변경 사항을 버릴까요?

# Revert commit
revert-commit-a8eb4900 = 커밋 되돌리기

# Revert
revert-a5822da3 = 되돌리기

# Creates a new commit undoing the changes from this commit.
creates-a-new-commit-undoing-7163de21 = 이 커밋의 변경 사항을 되돌리는 새 커밋을 만듭니다.

# Revert {hash} ({subject})?
revert-hash-subject-9c7aa76d = { $hash } ({ $subject })을(를) 되돌릴까요?

# New branch
new-branch-8982d81b = 새 브랜치

# Create
create-990de47d = 만들기

# Branch name
branch-name-636eca9c = 브랜치 이름

# Enter a valid branch name without spaces
enter-a-valid-branch-name-72396fda = 공백 없이 올바른 브랜치 이름을 입력하세요

# Based on
based-on-227ae265 = 기준

# Rename branch
rename-branch-efabf171 = 브랜치 이름 바꾸기

# New tag
new-tag-d0a550a1 = 새 태그

# Tag {target}
tag-target-981be18e = { $target }에 태그 지정

# Tag name
tag-name-e96325c2 = 태그 이름

# Enter a valid tag name without spaces
enter-a-valid-tag-name-07e58d9a = 공백 없이 올바른 태그 이름을 입력하세요

# Remote
remote-0da0f373 = 원격

# Save remote
save-remote-059e4c6e = 원격 저장

# Remote URL
remote-url-631e16fa = 원격 URL

# https://github.com/user/project or git@host:user/project.git
https-github-com-user-project-2012adc4 = https://github.com/user/project 또는 git@host:user/project.git

# In Git panel
in-git-panel-d276d12c = Git 패널에서

# when a Git project is open
when-a-git-project-is-99cba23b = Git 프로젝트가 열려 있을 때

# Git: Commit
git-commit-b52b3a60 = Git: 커밋

# Open Git changes to commit staged edits
open-git-changes-to-commit-90c11d9d = Git 변경 사항을 열어 스테이징된 편집을 커밋

# Git: Switch branch
git-switch-branch-f182ab2f = Git: 브랜치 전환

# Open Git branches to switch branches
open-git-branches-to-switch-6ba96910 = Git 브랜치를 열어 브랜치 전환

# Git: New branch
git-new-branch-f9e9b8ef = Git: 새 브랜치

# Create a new Git branch from HEAD
create-a-new-git-branch-8eab2092 = HEAD에서 새 Git 브랜치 만들기

# Git: Fetch
git-fetch-da8250b7 = Git: 페치

# Fetch updates from the remote
fetch-updates-from-the-remote-2560942a = 원격에서 업데이트 페치

# Git: Pull
git-pull-716ec8ea = Git: 풀

# Pull updates from the remote
pull-updates-from-the-remote-d055cf27 = 원격에서 업데이트 풀

# Git: Push
git-push-6f4e7219 = Git: 푸시

# Push commits to the remote
push-commits-to-the-remote-30187c8b = 커밋을 원격에 푸시

# Git: Refresh
git-refresh-421cdf08 = Git: 새로 고침

# Refresh Git status, branches and log
refresh-git-status-branches-and-a4737fe9 = Git 상태, 브랜치, 기록 새로 고침

# Git: Toggle panel
git-toggle-panel-be853213 = Git: 패널 접기/펼치기

# Fold or unfold the Git panel
fold-or-unfold-the-git-52a9ae18 = Git 패널을 접거나 펼치기

# Git
git-b6b5540b = Git

# The history is read from GitHub.
the-history-is-read-from-cebc8003 = 기록은 GitHub에서 읽습니다.

# No commits yet
no-commits-yet-5e49bf52 = 아직 커밋이 없습니다

# Load more
load-more-2b7b053e = 더 불러오기

# Continue on GitHub
continue-on-github-967daa5c = GitHub에서 계속

# Branch here
branch-here-2af8fc19 = 여기서 브랜치

# Tag…
tag-4befbd0f = 태그…

# Copy hash
copy-hash-0efb1aac = 해시 복사

# Copied {hash}
copied-hash-0530bc03 = { $hash } 복사됨

# Loading…
loading-2e7e4ae3 = 불러오는 중…

# Changed items ({count})
changed-items-count-4d5fe8ad = 변경된 항목 ({ $count })

# Enter a valid directory name
enter-a-valid-directory-name-044835fa = 올바른 디렉터리 이름을 입력하세요

# A project is there already. Choose another directory.
a-project-is-there-already-5794e32c = 이미 프로젝트가 있습니다. 다른 디렉터리를 선택하세요.

# {repository} has no {app} project yet. Open a document and use Connect repository to put it there.
repository-has-no-app-project-433858a1 = { $repository }에 아직 { $app } 프로젝트가 없습니다. 문서를 열고 저장소 연결로 넣으세요.

# Which repository may {app} use?
which-repository-may-app-use-d6636370 = { $app }가 사용할 저장소는 무엇인가요?

# Which repository?
which-repository-150a52eb = 어느 저장소인가요?

# Which project in {repository}?
which-project-in-repository-cb66fae3 = { $repository }의 어느 프로젝트인가요?

# Where in {repository}?
where-in-repository-c5dec6ce = { $repository }의 어디에 저장할까요?

# GitHub first asks if {app} may act for you, then you tick the repositories. {app} can read and push to every repository you tick, and no other. It never gets admin access.
github-first-asks-if-app-e412c302 = GitHub에서 먼저 { $app }이(가) 사용자를 대신해 작업해도 되는지 묻고, 그다음 저장소를 체크합니다. { $app }은(는) 체크한 저장소만 읽고 푸시할 수 있습니다. 관리자 권한은 갖지 않습니다.

# I have chosen
i-have-chosen-3d4b2998 = 선택했습니다

# Choose the repository on GitHub's page, then come back here.
choose-the-repository-on-github-65d17f92 = GitHub 페이지에서 저장소를 선택한 다음 여기로 돌아오세요.

# Open
open-538b10e9 = 열기…

# The document is saved there as a project. It is on GitHub once you commit it in the Git panel.
the-document-is-saved-there-13a5eafb = 문서가 그곳에 프로젝트로 저장됩니다. Git 패널에서 커밋하면 GitHub에 올라갑니다.

# Directory
directory-94226a28 = 디렉터리

# Top of the repository
top-of-the-repository-77ec317e = 저장소 최상위

# Choose on GitHub
choose-on-github-07ad6fe0 = GitHub에서 선택

# On GitHub, pick "Only select repositories" and choose the one your project is in or goes into.
on-github-pick-only-select-1f6bd8df = GitHub에서 "Only select repositories"를 고르고 프로젝트가 있거나 넣을 저장소를 선택하세요.

# {app} has no repository yet
app-has-no-repository-yet-bd57b8ef = { $app }에 아직 저장소가 없습니다

# Connect
connect-db89a899 = 연결

# Add another…
add-another-d60d9da3 = 다른 저장소 추가…

# Waiting for GitHub…
waiting-for-github-9163a29c = GitHub를 기다리는 중…

# Ask GitHub for access to {repository}?
ask-github-for-access-to-f01b2124 = GitHub에 { $repository } 접근을 요청할까요?

# {app} is not signed in to GitHub any more. Your work is saved here meanwhile.
app-is-not-signed-in-655ab232 = { $app }이(가) 더 이상 GitHub에 로그인되어 있지 않습니다. 작업은 여기에 저장되어 있습니다.

# Disconnect {repository}?
disconnect-repository-1b6c5d22 = { $repository } 연결을 해제할까요?

# Disconnect
disconnect-da84790b = 연결 해제

# Permissions on GitHub
permissions-on-github-e32e3c23 = GitHub 권한

# Changes not committed: {count}. They will not be on GitHub.
changes-not-committed-count-they-42f1daba = 커밋되지 않은 변경: { $count }. GitHub에는 남지 않습니다.

# The files on GitHub stay. {app} forgets its copy here and its access. What is open stays open, unsaved until you save it somewhere.
the-files-on-github-stay-98fdb1dd = GitHub의 파일은 그대로 남습니다. { $app }는 여기의 사본과 접근 권한을 잊습니다. 열려 있는 것은 열린 채로 남으며, 어딘가에 저장할 때까지 저장되지 않은 상태입니다.

# {repository} is disconnected here. GitHub could not be reached, so it was not told.
repository-is-disconnected-here-github-ebac8ca6 = { $repository } 연결을 여기서 해제했습니다. GitHub에 연결할 수 없어 GitHub에는 알리지 못했습니다.

# Open from GitHub…
open-from-github-54b9b19c = GitHub에서 열기…

# Connect repository…
connect-repository-85c124bb = 저장소 연결…

# Disconnect repository…
disconnect-repository-88d37a55 = 저장소 연결 해제…

# Save as
save-as-05e6edd8 = 다른 이름으로 저장

# Project on GitHub…
project-on-github-6c1f0988 = GitHub의 프로젝트…

# GitHub gave no access: it was declined on its page.
github-gave-no-access-it-0925d040 = GitHub 페이지에서 거부되어 접근할 수 없습니다.

# GitHub's answer came too late. Try again.
github-s-answer-came-too-92fa6a35 = GitHub의 응답이 너무 늦었습니다. 다시 시도하세요.

# {app} has no access to this repository. Add it on GitHub, or pick another.
app-has-no-access-to-b47f12e7 = { $app }가 이 저장소에 접근할 수 없습니다. GitHub에서 추가하거나 다른 저장소를 고르세요.

# Access to GitHub is needed first. Use Open from GitHub to connect the repository again.
access-to-github-is-needed-77a430de = 먼저 GitHub 접근이 필요합니다. GitHub에서 열기로 저장소를 다시 연결하세요.

# The browser blocked GitHub's window. Allow pop-ups for this page and try again.
the-browser-blocked-github-s-b3b4fd7c = 브라우저가 GitHub 창을 차단했습니다. 이 페이지의 팝업을 허용하고 다시 시도하세요.

# Signing in to GitHub does not work right now. Try again later.
signing-in-to-github-does-f105f9ad = 지금은 GitHub에 로그인할 수 없습니다. 나중에 다시 시도하세요.

# GitHub can't be reached. Your work is saved here; try again when you are online.
github-can-t-be-reached-e3e18a31 = GitHub에 연결할 수 없습니다. 작업은 여기에 저장되어 있으니 온라인일 때 다시 시도하세요.

# GitHub asks to wait a while before going on.
github-asks-to-wait-a-41b32f18 = GitHub가 잠시 기다려 달라고 합니다.

# GitHub has newer commits. Pull them, then commit again.
github-has-newer-commits-pull-62153070 = GitHub에 새 커밋이 있습니다. 풀한 다음 다시 커밋하세요.

# Commit or discard your changes first
commit-or-discard-your-changes-a69195a5 = 먼저 변경 사항을 커밋하거나 취소하세요

# This branch has commits that are not merged, so it stays.
this-branch-has-commits-that-a88163ee = 병합되지 않은 커밋이 있어 이 브랜치는 남습니다.

# This changes files in .github/workflows. GitHub needs a permission for that which {app} never asks for. Do it on GitHub or with git.
this-changes-files-in-github-a0e34d6a = .github/workflows의 파일이 변경됩니다. GitHub은 { $app }이(가) 절대 요청하지 않는 권한을 요구합니다. GitHub에서 또는 git으로 하세요.

# GitHub does not take that name. There may be one like it already.
github-does-not-take-that-621ebd4f = GitHub에서 이 이름을 받지 않습니다. 이미 있는 이름일 수 있습니다.

# Choose a side for each conflict first
choose-a-side-for-each-be5f1df6 = 먼저 각 충돌에서 한쪽을 선택하세요

# GitHub answered with error {status}. Try again later.
github-answered-with-error-status-d0f67778 = GitHub가 오류 { $status }로 응답했습니다. 나중에 다시 시도하세요.

# Changes
changes-7ec50eea = 변경 사항

# Branches
branches-831f1b09 = 브랜치

# History
history-7d96597f = 기록

# Detached ({hash})
detached-hash-91cd8342 = 분리됨 ({ $hash })

# Unborn branch
unborn-branch-414b4bab = 커밋 없는 브랜치

# Fetch
fetch-533a3183 = 페치

# Pull ({count} behind)
pull-count-behind-7181e91a = 풀 ({ $count }개 뒤처짐)

# Pull
pull-ea87109e = 풀

# Push ({count} ahead)
push-count-ahead-a146d384 = 푸시 ({ $count }개 앞섬)

# Push
push-f0c9fffd = 푸시

# Refresh
refresh-0815aad4 = 새로 고침

# Add remote…
add-remote-73e67334 = 원격 추가…
"""
