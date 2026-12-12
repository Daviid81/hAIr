$scriptPath = Join-Path $PSScriptRoot "..\iniciar-proyecto.ps1"
$tokens = $null
$parseErrors = $null
$scriptAst = [System.Management.Automation.Language.Parser]::ParseFile(
    $scriptPath,
    [ref]$tokens,
    [ref]$parseErrors
)

Describe "iniciar-proyecto schema initialization" {
    It "checks and initializes the database automatically during startup" {
        $parseErrors.Count | Should Be 0

        $calls = $scriptAst.FindAll({
            param($node)
            $node -is [System.Management.Automation.Language.CommandAst] -and
                $node.GetCommandName() -eq "Initialize-DatabaseIfNeeded"
        }, $true)

        $calls.Count | Should Be 1
        $conditionalAncestors = @()
        $ancestor = $calls[0].Parent
        while ($null -ne $ancestor) {
            if ($ancestor -is [System.Management.Automation.Language.IfStatementAst]) {
                $conditionalAncestors += $ancestor
            }
            $ancestor = $ancestor.Parent
        }

        $conditionalAncestors.Count | Should Be 0
        $scriptAst.Extent.Text | Should Not Match '\$InstalarEsquema'
    }
}
