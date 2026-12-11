$scriptPath = Join-Path $PSScriptRoot "..\iniciar-proyecto.ps1"
$tokens = $null
$parseErrors = $null
$scriptAst = [System.Management.Automation.Language.Parser]::ParseFile(
    $scriptPath,
    [ref]$tokens,
    [ref]$parseErrors
)

Describe "iniciar-proyecto schema initialization" {
    It "only imports the schema when explicitly requested" {
        $parseErrors.Count | Should Be 0

        $calls = $scriptAst.FindAll({
            param($node)
            $node -is [System.Management.Automation.Language.CommandAst] -and
                $node.GetCommandName() -eq "Initialize-DatabaseIfNeeded"
        }, $true)

        $calls.Count | Should Be 1
        $ancestor = $calls[0].Parent
        while ($null -ne $ancestor -and
            $ancestor -isnot [System.Management.Automation.Language.IfStatementAst]) {
            $ancestor = $ancestor.Parent
        }

        $ancestor | Should Not BeNullOrEmpty
        $ancestor.Clauses[0].Item1.Extent.Text | Should Match '\$InstalarEsquema'
    }
}
