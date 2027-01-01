package com.isycat.ditto.github.ui.words

/** What the git panel and its dialogs say in Swedish, as a Fluent file: each message under the English it says, named by its [toolkit.text.messageId]. */
internal const val SWEDISH_GIT_WORDS: String = $$"""
# {count} days
count-days-2a7dbeef = { $count } dagar

# yesterday
yesterday-63fe3327 = i går

# just now
just-now-a715ef0f = nyss

# {count} min
count-min-ec3dbac0 = { $count } min

# {count} h
count-h-dee03e6c = { $count } h

# {day}, {time}
day-time-7a3b392c = { $day }, { $time }

# today
today-420372be = i dag

# Git problem: {why}
git-problem-why-1c4eefb6 = Problem med Git: { $why }

# Enter a commit message first
enter-a-commit-message-first-55e4a6ee = Skriv ett commitmeddelande först

# Stage at least one change before committing
stage-at-least-one-change-77e7eb15 = Stagea minst en ändring innan du committar

# Enter a valid Git URL or HTTPS link
enter-a-valid-git-url-29f27c41 = Ange en giltig Git-URL eller HTTPS-länk

# Project updated on disk, but could not be reloaded: {why}
project-updated-on-disk-but-41bf0029 = Projektet uppdaterades på disken men kunde inte läsas in igen: { $why }

# The branches are read from GitHub.
the-branches-are-read-from-aa1bf265 = Brancherna läses från GitHub.

# Filter branches…
filter-branches-2f7712cd = Filtrera brancher…

# New branch…
new-branch-b62cc807 = Ny branch…

# Local ({count})
local-count-f6fde8f2 = Lokala ({ $count })

# Branches ({count})
branches-count-2fa7c9a3 = Brancher ({ $count })

# Remote ({count})
remote-count-08fbdd55 = Remote ({ $count })

# Tags ({count})
tags-count-4840c6ca = Taggar ({ $count })

# New tag…
new-tag-fb702485 = Ny tagg…

# No tags yet
no-tags-yet-5ee1d055 = Inga taggar än

# Switch
switch-d9f3d991 = Byt

# New branch from here
new-branch-from-here-010a5205 = Ny branch härifrån

# Rename
rename-c80631f3 = Byt namn

# Delete
delete-5797ea6a = Ta bort

# Checkout locally
checkout-locally-9b3a8f71 = Checka ut lokalt

# Branch from tag
branch-from-tag-3c8205cf = Branch från taggen

# Merge into {branch}
merge-into-branch-7b8bf031 = Merga in i { $branch }

# Conflicts ({count})
conflicts-count-61b41606 = Konflikter ({ $count })

# Abort merge
abort-merge-1d3cfe29 = Avbryt merge

# Abort revert
abort-revert-46cd09b5 = Avbryt revert

# Keep ours
keep-ours-62c1b37f = Behåll vår

# Keep theirs
keep-theirs-27b77025 = Behåll deras

# Staged ({count})
staged-count-fe2bb7ed = Stageade ({ $count })

# Unstage all
unstage-all-7872b607 = Avstagea alla

# Unstage
unstage-369eb574 = Avstagea

# Changes ({count})
changes-count-53656e94 = Ändringar ({ $count })

# Stage all
stage-all-948c78f2 = Stagea alla

# Discard
discard-1e706c21 = Släng

# Stage
stage-2e160bcd = Stagea

# Commit
commit-7960de1c = Committa

# Commit ({count})
commit-count-4290404e = Committa ({ $count })

# Unsaved edits in open document
unsaved-edits-in-open-document-5992d042 = Osparade ändringar i det öppna dokumentet

# Save
save-4d2d5d68 = Spara

# Save & commit
save-commit-0f6adcfb = Spara och committa

# Nothing to commit
nothing-to-commit-d4404fa0 = Inget att committa

# Loading diff…
loading-diff-c4eac624 = Läser in skillnader…

# Nothing to show here
nothing-to-show-here-e5d6d29e = Inget att visa här

# Ours
ours-00e5729e = Vår

# Theirs
theirs-79baa09c = Deras

# Commit message…
commit-message-08a9a36f = Commitmeddelande…

# Modified
modified-dd13a6b2 = Ändrad

# Added
added-b35c3185 = Tillagd

# Deleted
deleted-f225740a = Borttagen

# Renamed
renamed-78c010b5 = Namnbytt

# Untracked
untracked-58917de0 = Ospårad

# Conflict
conflict-77d3e0ef = Konflikt

# Unsaved or uncommitted changes
unsaved-or-uncommitted-changes-953995bc = Osparade eller ocommittade ändringar

# Save & switch
save-switch-db66b936 = Spara och byt

# Discard & switch
discard-switch-f60128e9 = Släng och byt

# Stash & switch
stash-switch-2e3229ac = Stasha och byt

# Your open project has unsaved or uncommitted changes. Choose what to do before switching.
your-open-project-has-unsaved-22839b72 = Ditt öppna projekt har osparade eller ocommittade ändringar. Välj vad som ska göras innan du byter.

# Switch to {branch}?
switch-to-branch-dc6d71b7 = Byta till { $branch }?

# Delete branch {branch}?
delete-branch-branch-30815df7 = Ta bort branchen { $branch }?

# It is deleted on GitHub, for everyone. A branch with commits that are not merged stays.
it-is-deleted-on-github-245a64ea = Den tas bort på GitHub, för alla. En branch med commits som inte är mergade blir kvar.

# Unmerged commits on this branch will be refused unless deleted separately.
unmerged-commits-on-this-branch-2faebdff = Har branchen commits som inte är mergade tas den inte bort.

# Delete tag {tag}?
delete-tag-tag-5ec281a1 = Ta bort taggen { $tag }?

# It is deleted on GitHub, for everyone. The commit it names stays.
it-is-deleted-on-github-39673230 = Den tas bort på GitHub, för alla. Den commit den namnger blir kvar.

# The commit it names stays.
the-commit-it-names-stays-2e7c056e = Den commit den namnger blir kvar.

# Discard changes
discard-changes-690c678c = Släng ändringar

# Uncommitted edits to this file will be lost.
uncommitted-edits-to-this-file-d9eec0b5 = Ocommittade ändringar i filen går förlorade.

# Discard changes to {item}?
discard-changes-to-item-b0536a37 = Slänga ändringarna i { $item }?

# Revert commit
revert-commit-a8eb4900 = Ångra commit

# Revert
revert-a5822da3 = Ångra

# Creates a new commit undoing the changes from this commit.
creates-a-new-commit-undoing-7163de21 = Skapar en ny commit som ångrar ändringarna från den här.

# Revert {hash} ({subject})?
revert-hash-subject-9c7aa76d = Ångra { $hash } ({ $subject })?

# New branch
new-branch-8982d81b = Ny branch

# Create
create-990de47d = Skapa

# Branch name
branch-name-636eca9c = Branchnamn

# Enter a valid branch name without spaces
enter-a-valid-branch-name-72396fda = Ange ett giltigt branchnamn utan mellanslag

# Based on
based-on-227ae265 = Utgår från

# Rename branch
rename-branch-efabf171 = Byt namn på branch

# New tag
new-tag-d0a550a1 = Ny tagg

# Tag {target}
tag-target-981be18e = Tagga { $target }

# Tag name
tag-name-e96325c2 = Taggnamn

# Enter a valid tag name without spaces
enter-a-valid-tag-name-07e58d9a = Ange ett giltigt taggnamn utan mellanslag

# Remote
remote-0da0f373 = Remote

# Save remote
save-remote-059e4c6e = Spara remote

# Remote URL
remote-url-631e16fa = Remotens URL

# https://github.com/user/project or git@host:user/project.git
https-github-com-user-project-2012adc4 = https://github.com/user/project eller git@host:user/project.git

# In Git panel
in-git-panel-d276d12c = I Git-panelen

# when a Git project is open
when-a-git-project-is-99cba23b = när ett Git-projekt är öppet

# Git: Commit
git-commit-b52b3a60 = Git: Committa

# Open Git changes to commit staged edits
open-git-changes-to-commit-90c11d9d = Öppna Git-ändringar för att committa det som är stageat

# Git: Switch branch
git-switch-branch-f182ab2f = Git: Byt branch

# Open Git branches to switch branches
open-git-branches-to-switch-6ba96910 = Öppna Git-brancher för att byta branch

# Git: New branch
git-new-branch-f9e9b8ef = Git: Ny branch

# Create a new Git branch from HEAD
create-a-new-git-branch-8eab2092 = Skapa en ny Git-branch från HEAD

# Git: Fetch
git-fetch-da8250b7 = Git: Fetch

# Fetch updates from the remote
fetch-updates-from-the-remote-2560942a = Hämta nytt från remoten

# Git: Pull
git-pull-716ec8ea = Git: Pull

# Pull updates from the remote
pull-updates-from-the-remote-d055cf27 = Hämta nytt från remoten och merga det

# Git: Push
git-push-6f4e7219 = Git: Push

# Push commits to the remote
push-commits-to-the-remote-30187c8b = Pusha commits till remoten

# Git: Refresh
git-refresh-421cdf08 = Git: Uppdatera

# Refresh Git status, branches and log
refresh-git-status-branches-and-a4737fe9 = Uppdatera Gits status, brancher och historik

# Git: Toggle panel
git-toggle-panel-be853213 = Git: Fäll ihop eller ut panelen

# Fold or unfold the Git panel
fold-or-unfold-the-git-52a9ae18 = Fäll ihop eller ut Git-panelen

# Git
git-b6b5540b = Git

# The history is read from GitHub.
the-history-is-read-from-cebc8003 = Historiken läses från GitHub.

# No commits yet
no-commits-yet-5e49bf52 = Inga commits än

# Load more
load-more-2b7b053e = Läs in fler

# Continue on GitHub
continue-on-github-967daa5c = Fortsätt på GitHub

# Branch here
branch-here-2af8fc19 = Branch härifrån

# Tag…
tag-4befbd0f = Tagga…

# Copy hash
copy-hash-0efb1aac = Kopiera hash

# Copied {hash}
copied-hash-0530bc03 = Kopierade { $hash }

# Loading…
loading-2e7e4ae3 = Läser in…

# Changed items ({count})
changed-items-count-4d5fe8ad = Ändrade objekt ({ $count })

# Enter a valid directory name
enter-a-valid-directory-name-044835fa = Ange ett giltigt katalognamn

# A project is there already. Choose another directory.
a-project-is-there-already-5794e32c = Där finns redan ett projekt. Välj en annan katalog.

# {repository} has no {app} project yet. Open a document and use Connect repository to put it there.
repository-has-no-app-project-433858a1 = { $repository } har inget { $app }-projekt än. Öppna ett dokument och använd Anslut repo för att lägga det där.

# Which repository may {app} use?
which-repository-may-app-use-d6636370 = Vilket repo får { $app } använda?

# Which repository?
which-repository-150a52eb = Vilket repo?

# Which project in {repository}?
which-project-in-repository-cb66fae3 = Vilket projekt i { $repository }?

# Where in {repository}?
where-in-repository-c5dec6ce = Var i { $repository }?

# GitHub first asks if {app} may act for you, then you tick the repositories. {app} can read and push to every repository you tick, and no other. It never gets admin access.
github-first-asks-if-app-e412c302 = GitHub frågar först om { $app } får agera åt dig, sedan kryssar du i repositoryn. { $app } kan läsa och pusha till varje repository du kryssar i, och inget annat. Det får aldrig administratörsåtkomst.

# I have chosen
i-have-chosen-3d4b2998 = Jag har valt

# Choose the repository on GitHub's page, then come back here.
choose-the-repository-on-github-65d17f92 = Välj repot på GitHubs sida och kom sedan tillbaka hit.

# Open
open-538b10e9 = Öppna…

# The document is saved there as a project. It is on GitHub once you commit it in the Git panel.
the-document-is-saved-there-13a5eafb = Dokumentet sparas där som ett projekt. Det finns på GitHub när du har committat det i Git-panelen.

# Directory
directory-94226a28 = Katalog

# Top of the repository
top-of-the-repository-77ec317e = Överst i repot

# Choose on GitHub
choose-on-github-07ad6fe0 = Välj på GitHub

# On GitHub, pick "Only select repositories" and choose the one your project is in or goes into.
on-github-pick-only-select-1f6bd8df = Välj "Only select repositories" på GitHub och sedan repot där projektet finns eller ska ligga.

# {app} has no repository yet
app-has-no-repository-yet-bd57b8ef = { $app } har inget repo än

# Connect
connect-db89a899 = Anslut

# Add another…
add-another-d60d9da3 = Lägg till ett till…

# Waiting for GitHub…
waiting-for-github-9163a29c = Väntar på GitHub…

# Ask GitHub for access to {repository}?
ask-github-for-access-to-f01b2124 = Be GitHub om åtkomst till { $repository }?

# {app} is not signed in to GitHub any more. Your work is saved here meanwhile.
app-is-not-signed-in-655ab232 = { $app } är inte längre inloggat på GitHub. Ditt arbete är sparat här under tiden.

# Disconnect {repository}?
disconnect-repository-1b6c5d22 = Koppla från { $repository }?

# Disconnect
disconnect-da84790b = Koppla från

# Permissions on GitHub
permissions-on-github-e32e3c23 = Behörigheter på GitHub

# Changes not committed: {count}. They will not be on GitHub.
changes-not-committed-count-they-42f1daba = Ändringar som inte är committade: { $count }. De kommer inte att finnas på GitHub.

# The files on GitHub stay. {app} forgets its copy here and its access. What is open stays open, unsaved until you save it somewhere.
the-files-on-github-stay-98fdb1dd = Filerna på GitHub finns kvar. { $app } glömmer sin kopia här och sin åtkomst. Det som är öppet förblir öppet, osparat tills du sparar det någonstans.

# {repository} is disconnected here. GitHub could not be reached, so it was not told.
repository-is-disconnected-here-github-ebac8ca6 = { $repository } är frånkopplat här. GitHub gick inte att nå och har inte fått veta det.

# Open from GitHub…
open-from-github-54b9b19c = Öppna från GitHub…

# Connect repository…
connect-repository-85c124bb = Anslut repo…

# Disconnect repository…
disconnect-repository-88d37a55 = Koppla från repo…

# Save as
save-as-05e6edd8 = Spara som

# Project on GitHub…
project-on-github-6c1f0988 = Projekt på GitHub…

# GitHub gave no access: it was declined on its page.
github-gave-no-access-it-0925d040 = GitHub gav ingen åtkomst: den nekades på sidan.

# GitHub's answer came too late. Try again.
github-s-answer-came-too-92fa6a35 = Svaret från GitHub kom för sent. Försök igen.

# {app} has no access to this repository. Add it on GitHub, or pick another.
app-has-no-access-to-b47f12e7 = { $app } har ingen åtkomst till repot. Lägg till det på GitHub eller välj ett annat.

# Access to GitHub is needed first. Use Open from GitHub to connect the repository again.
access-to-github-is-needed-77a430de = Åtkomst till GitHub behövs först. Använd Öppna från GitHub för att ansluta repot igen.

# The browser blocked GitHub's window. Allow pop-ups for this page and try again.
the-browser-blocked-github-s-b3b4fd7c = Webbläsaren blockerade GitHubs fönster. Tillåt popupfönster för sidan och försök igen.

# Signing in to GitHub does not work right now. Try again later.
signing-in-to-github-does-f105f9ad = Det går inte att logga in på GitHub just nu. Försök igen senare.

# GitHub can't be reached. Your work is saved here; try again when you are online.
github-can-t-be-reached-e3e18a31 = GitHub kan inte nås. Ditt arbete är sparat här; försök igen när du är online.

# GitHub asks to wait a while before going on.
github-asks-to-wait-a-41b32f18 = GitHub ber dig vänta en stund.

# GitHub has newer commits. Pull them, then commit again.
github-has-newer-commits-pull-62153070 = GitHub har nyare commits. Hämta dem med Pull och committa sedan igen.

# Commit or discard your changes first
commit-or-discard-your-changes-a69195a5 = Committa eller släng dina ändringar först

# This branch has commits that are not merged, so it stays.
this-branch-has-commits-that-a88163ee = Branchen har commits som inte är mergade, så den blir kvar.

# This changes files in .github/workflows. GitHub needs a permission for that which {app} never asks for. Do it on GitHub or with git.
this-changes-files-in-github-a0e34d6a = Det här ändrar filer i .github/workflows. För det kräver GitHub en behörighet som { $app } aldrig ber om. Gör det på GitHub eller med git.

# GitHub does not take that name. There may be one like it already.
github-does-not-take-that-621ebd4f = GitHub tar inte emot namnet. Det kanske redan finns.

# Choose a side for each conflict first
choose-a-side-for-each-be5f1df6 = Välj först en sida för varje konflikt

# GitHub answered with error {status}. Try again later.
github-answered-with-error-status-d0f67778 = GitHub svarade med fel { $status }. Försök igen senare.

# Changes
changes-7ec50eea = Ändringar

# Branches
branches-831f1b09 = Brancher

# History
history-7d96597f = Historik

# Detached ({hash})
detached-hash-91cd8342 = Frikopplad ({ $hash })

# Unborn branch
unborn-branch-414b4bab = Branch utan commits

# Fetch
fetch-533a3183 = Fetch

# Pull ({count} behind)
pull-count-behind-7181e91a = Pull ({ $count } efter)

# Pull
pull-ea87109e = Pull

# Push ({count} ahead)
push-count-ahead-a146d384 = Push ({ $count } före)

# Push
push-f0c9fffd = Push

# Refresh
refresh-0815aad4 = Uppdatera

# Add remote…
add-remote-73e67334 = Lägg till remote…
"""
