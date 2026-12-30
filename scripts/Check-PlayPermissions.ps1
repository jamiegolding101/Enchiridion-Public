# Inspect the compiled manifest. An uncapped legacy storage grant must stop the build.
param([Parameter(Mandatory)][xml]$Manifest, [switch]$PersonalPreview)
$ErrorActionPreference='Stop'
$android='http://schemas.android.com/apk/res/android'
$expected=@('INTERNET','ACCESS_NETWORK_STATE','USE_BIOMETRIC','POST_NOTIFICATIONS','RECEIVE_BOOT_COMPLETED','WRITE_EXTERNAL_STORAGE')
if ($PersonalPreview) {
    # Keep network state for scheduled jobs. Storage providers handle their own sync.
    $expected = @($expected | Where-Object { $_ -ne 'INTERNET' })
    $filters = @($Manifest.SelectNodes('/manifest/application/activity/intent-filter'))
    if ($filters.Count -ne 1 -or $filters[0].SelectNodes('data').Count -ne 0 -or
        $filters[0].SelectNodes('action').Count -ne 1 -or $filters[0].SelectNodes('category').Count -ne 1 -or
        $filters[0].action.name -cne 'android.intent.action.MAIN' -or
        $filters[0].category.name -cne 'android.intent.category.LAUNCHER') {
        throw 'Personal requires only the launcher activity filter.'
    }
}
$nodes=@($Manifest.SelectNodes('/manifest/*[starts-with(local-name(),"uses-permission")]'))
if($nodes.Count -ne $expected.Count){throw 'Unexpected permission count.'}
$seen=@()
foreach($node in $nodes){
    $name=$node.GetAttribute('name',$android)
    if($node.LocalName -cne 'uses-permission' -or $name -cnotin @($expected | ForEach-Object {"android.permission.$_"}) -or $name -cin $seen){
        throw 'Unexpected or repeated permission.'
    }
    $seen+=$name
    if($name -ceq 'android.permission.WRITE_EXTERNAL_STORAGE'){
        if($node.GetAttribute('maxSdkVersion',$android) -cne '28'){throw 'Legacy Downloads permission must end at API 28.'}
    }elseif($node.HasAttribute('maxSdkVersion',$android)){throw 'Unexpected permission restriction.'}
}
