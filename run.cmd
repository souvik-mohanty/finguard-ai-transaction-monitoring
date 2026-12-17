@echo off
rem Run the sibling Windows launcher even when invoked from another directory.
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\run-local.ps1" %*
rem Propagate the PowerShell process status back to the calling shell.
exit /b %ERRORLEVEL%

rem TECHNICAL OVERVIEW
rem
rem Responsibility
rem Provides the Windows command-line entry point for the
rem local launcher.
rem
rem How the file fits into FinGuard
rem It forwards all arguments to the PowerShell script and
rem returns its exit code.
rem
rem Why the boundary exists
rem Windows users need one short command to control the
rem stack.
rem
rem Execution and data flow
rem The batch wrapper resolves the PowerShell script
rem relative to its own path, forwards user arguments and
rem returns the script's exit status. It is the single
rem command used by the local Windows setup.
rem
rem Design reasoning and trade-offs
rem Keeping the wrapper small lets the PowerShell launcher
rem own process management, credentials loading, and
rem startup checks. The wrapper can be called by another
rem script that relies on the return code.
rem
rem First place to read
rem Run the sibling Windows launcher even when invoked
rem from another directory.
rem
rem Second place to read
rem Propagate the PowerShell process status back to the
rem calling shell.
rem
rem Trace the caller and dependencies
rem Locate the caller or runtime that reads this file,
rem then inspect which arguments, ports, paths or files it
rem expects.
rem
rem Check the contract before editing
rem Check the consumer of the generated output before
rem changing a name or path that crosses a service
rem boundary.
rem
rem Verify the behavior
rem Verify changes through the normal build or launch
rem command and inspect output from the affected service.
rem
rem Before extending the implementation
rem Use an existing caller or test as a concrete example.
rem Track where each value changes representation, where
rem errors surface, and which component owns the resulting
rem state.
rem


rem What this does: Provides the Windows command-line entry point for the local launcher.
rem How it works: It forwards all arguments to the PowerShell script and returns its exit code.

rem Why this file is needed: Windows users need one short command to control the stack.

rem Beginner explanation: When you type run.cmd, it starts the PowerShell launcher and passes along options such as stop or status.
