/*
Hubitat App For August Home

Original work Copyright 2020 - Taylor Brown (@thecloudtaylor)
Fork maintained by classic-dave (https://github.com/classic-dave)
Original repository: https://github.com/thecloudtaylor/hubitat-augustlock

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

Changelog:
  11-25-2020 : Initial (thecloudtaylor)
  11-28-2020 : 0.0.1 Alpha (thecloudtaylor)
  2026-07-02 : 0.2.1 Fork (classic-dave, based on upstream 0.2.0)
    - Fix: sendVerificationCodeRequest was wrapping the verification value in a
      single-element array ({"value":["..."]}), which the August API rejected with
      'body.value must be one of [string]'. Now sends the bare string via the same
      map/httpPostJson pattern used everywhere else.
    - Fix: grandChildDeviceHandler switch used the label 'defaultValue:' instead of
      the 'default:' case, so the fallback branch never executed.
    - Fix: setCode logged a "deleteCode" error message (copy/paste); corrected.
    - Cleanup: removed dead 'reHeaders' assignment in sessionRequest, removed repeated
      stale example-response comments, corrected typos.
    - username/password inputs commit immediately (submitOnChange) so the Login button
      always sees the entered values.
    - Added importUrl for in-hub updates from this fork.

Considerable inspiration and examples thanks to: https://github.com/snjoetw/py-august
*/


import groovy.json.JsonSlurper
import groovy.json.JsonOutput
import groovy.transform.Field


@Field static String global_apiURL = "https://api-production.august.com"
@Field static String global_HeaderApiKey = "79fd0eb6-381d-4adf-95a0-47721289d1d9"
@Field static String global_HeaderUserAgent = "August/2019.12.16.4708 CFNetwork/1121.2.2 Darwin/19.3.0"
@Field static String global_HeaderAcceptVersion = "0.0.1"



definition(
        name: "August Home",
        namespace: "classic-dave",
        author: "classic-dave (fork of Taylor Brown / @thecloudtaylor)",
        description: "August Home App and Driver",
        category: "DoorLock",
        importUrl: "https://raw.githubusercontent.com/classic-dave/hubitat-augustlock/main/augusthomeapp.groovy",
        iconUrl: "",
        iconX2Url: "")

preferences
{
    page(name: "mainPage")
    page(name: "loginPage", title: "Login Options", install: true)
    page(name: "debugPage", title: "Debug Options", install: true)
}

mappings {
    path("/handleAuth") {
        action: [
            GET: "handleAuthRedirect"
        ]
    }
}

def mainPage() {
    dynamicPage(name: "mainPage", title: "Setup connection to August Home and Discover devices", install: true, uninstall: true) {

        getLoginLink()

        getDiscoverButton()

        section {
            input name: "debugOutput", type: "bool", title: "Enable Debug Logging?", defaultValue: false, submitOnChange: true
        }

        listDiscoveredDevices()

        getDebugLink()
    }
}

def loginPage()
{
    dynamicPage(name:"loginPage", title: "Login Options", install: false, uninstall: false) {
        section {
            paragraph "August Login Options"
        }
        getLoginOptions()
        getTwoFA()
    }
}

def debugPage() {
    dynamicPage(name:"debugPage", title: "Debug", install: false, uninstall: false) {
        section {
            paragraph "Debug buttons"
        }
        section {
            input 'refreshToken', 'button', title: 'Force Token Refresh', submitOnChange: true
        }
        section {
            input 'deleteDevices', 'button', title: 'Delete all devices', submitOnChange: true
        }
        section {
            input 'refreshLocks', 'button', title: 'Refresh all locks', submitOnChange: true
        }
        section {
            input 'initialize', 'button', title: 'initialize', submitOnChange: true
        }
    }
}

def getLoginOptions()
{
    section
    {
        input name: "loginMethod", type: "enum", title: "Authentication Method", options: ["email", "phone"], required: true, defaultValue: "phone", submitOnChange: true
        input name: "username", type: "text", title: "Username (email, or phone as +[countrycode][number], e.g. +19195551234)", description: "August Username", required: true, submitOnChange: true
        input name: "password", type: "password", title: "Password", description: "August Password", required: true, submitOnChange: true
        input 'login', 'button', title: 'Login', submitOnChange: true
    }
}

def getTwoFA()
{
    section
    {
        if (state.twoFAneeded != false)
        {
            input name: "twoFAcode", type: "text", title: "Two factor auth code", description: "AuthCode", required: true
            input 'verify', 'button', title: 'Verify', submitOnChange: true
        }
    }
}

def LogDebug(logMessage)
{
    if(settings?.debugOutput)
    {
        log.debug "${logMessage}";
    }
}

def LogInfo(logMessage)
{
    log.info "${logMessage}";
}

def LogWarn(logMessage)
{
    log.warn "${logMessage}";
}

def LogError(logMessage)
{
    log.error "${logMessage}";
}

def installed()
{
    LogInfo("Installing August Home.");
    state.twoFAneeded = false;
}

def initialize()
{
    LogInfo("Initializing August Home.");
    unschedule()
    refreshToken()
    refreshLocks()

    if (refreshIntervals != "0" && refreshIntervals != null)
    {
        def cronString = ('0 */' + refreshIntervals + ' * ? * *')
        LogDebug("Scheduling Refresh cronstring: ${cronString}")
        schedule(cronString, refreshLocks)
    }
    else
    {
        LogInfo("Auto Refresh Disabled.")
    }
}

def updated()
{
    LogDebug("Updated with config: ${settings}");
    initialize();
}

def uninstalled()
{
    LogInfo("Uninstalling August Home.");
    unschedule()
    for (device in getChildDevices())
    {
        deleteChildDevice(device.deviceNetworkId)
    }
}

def sessionRequest(loginMethod, userName, password)
{
    LogDebug("sessionRequest()");

    def installID = getHubUID()
    def identifier = "${loginMethod}:${userName}"

    def uri = global_apiURL + '/session'

    def headers = [
        "Accept-Version":global_HeaderAcceptVersion,
        "x-august-api-key":global_HeaderApiKey,
        "x-kease-api-key":global_HeaderApiKey,
        "Content-Type":"application/json",
        "User-Agent":global_HeaderUserAgent
    ]
    def body = [
        "installId": installID,
        "identifier": identifier,
        "password": password,
    ]

    def params = [ uri: uri, headers:headers, body: body]
    LogDebug("sessionRequest-params ${params}")

    try
    {
        httpPostJson(params) { response ->
            def reCode = response.getStatus();
            def reJson = response.getData();
            LogDebug("reCode: ${reCode}")
            LogDebug("reJson: ${reJson}")

            state.access_token = response.getHeaders("x-august-access-token").value[0].toString()
            LogDebug("AccessToken: ${state.access_token}")
        }
    }
    catch (groovyx.net.http.HttpResponseException e)
    {
        LogError("sessionRequest failed -- ${e.getLocalizedMessage()}: ${e.response.data}")
        return false;
    }
}

def sendVerificationCodeRequest(loginMethod, userName)
{
    LogDebug("sendVerificationCodeRequest()");

    def uri = ""
    if (loginMethod == "email")
    {
        uri = global_apiURL + '/validation/email'
    }
    else if (loginMethod == "phone")
    {
        uri = global_apiURL + '/validation/phone'
    }
    else
    {
        LogError("Invalid verification type: ${loginMethod}")
        return false;
    }

    def headers = [
        "Accept-Version":global_HeaderAcceptVersion,
        "x-august-api-key":global_HeaderApiKey,
        "x-kease-api-key":global_HeaderApiKey,
        "Content-Type":"application/json",
        "User-Agent":global_HeaderUserAgent,
        "x-august-access-token":state.access_token
    ]
    // NOTE: "value" must be a bare string. Wrapping it in a list produces
    // {"value":["..."]} which the API rejects: 'body.value must be one of [string]'.
    def body = [
        "value":userName
    ]

    def params = [ uri: uri, headers:headers, body: body]
    LogDebug("sendVerificationCodeRequest-params ${params}")

    try
    {
        httpPostJson(params) { response ->
            def reCode = response.getStatus();
            def reJson = response.getData();
            LogDebug("reCode: ${reCode}")
            LogDebug("reJson: ${reJson}")
            state.twoFAneeded = true;
        }
    }
    catch (groovyx.net.http.HttpResponseException e)
    {
        LogError("sendVerificationCodeRequest failed -- ${e.getLocalizedMessage()}: ${e.response.data}")
        return false;
    }
}

def sendVerificationCodeResponse(loginMethod, userName, verificationCode)
{
    LogDebug("sendVerificationCodeResponse()");

    def uri = ""
    def body = []

    if (loginMethod == "email")
    {
        uri = global_apiURL + '/validate/email'
        body = [
            "email":userName,
            "code":verificationCode
        ]
    }
    else if (loginMethod == "phone")
    {
        uri = global_apiURL + '/validate/phone'
        body = [
            "phone":userName,
            "code":verificationCode
        ]
    }
    else
    {
        LogError("Invalid validate type: ${loginMethod}")
        return false;
    }

    def headers = [
        "Accept-Version":global_HeaderAcceptVersion,
        "x-august-api-key":global_HeaderApiKey,
        "x-kease-api-key":global_HeaderApiKey,
        "Content-Type":"application/json",
        "User-Agent":global_HeaderUserAgent,
        "x-august-access-token":state.access_token
    ]

    def params = [ uri: uri, headers:headers, body: body]
    LogDebug("sendVerificationCodeResponse-params ${params}")

    try
    {
        httpPostJson(params) { response ->
            def reCode = response.getStatus();
            def reJson = response.getData();
            LogDebug("reCode: ${reCode}")
            LogDebug("reJson: ${reJson}")
            state.access_token = response.getHeaders("x-august-access-token").value[0].toString()
            LogDebug("AccessToken: ${state.access_token}")
            state.twoFAneeded = false;
        }
    }
    catch (groovyx.net.http.HttpResponseException e)
    {
        LogError("sendVerificationCodeResponse failed -- ${e.getLocalizedMessage()}: ${e.response.data}")
        return false;
    }
}

def refreshToken()
{
    LogDebug("refreshToken()");

    def uri = global_apiURL + '/users/houses/mine'
    def body = []

    def headers = [
        "Accept-Version":global_HeaderAcceptVersion,
        "x-august-api-key":global_HeaderApiKey,
        "x-kease-api-key":global_HeaderApiKey,
        "Content-Type":"application/json",
        "User-Agent":global_HeaderUserAgent,
        "x-august-access-token":state.access_token
    ]

    def params = [ uri: uri, headers:headers, body: body]
    LogDebug("refreshToken-params ${params}")

    try
    {
        httpGet(params) { response ->
            def reCode = response.getStatus();
            def reJson = response.getData();
            LogDebug("reCode: ${reCode}")
            LogDebug("reJson: ${reJson}")
            state.access_token = response.getHeaders("x-august-access-token").value[0].toString()
            LogDebug("AccessToken: ${state.access_token}")
        }
    }
    catch (groovyx.net.http.HttpResponseException e)
    {
        LogError("refreshToken failed -- ${e.getLocalizedMessage()}: ${e.response.data}")
        return false;
    }

    def runTime = new Date()
    runTime.setHours(24)
    runOnce(runTime, refreshToken)
    LogInfo("Token Refreshed, next refresh in 24 hours.")
}

def discoverLocks()
{
    LogDebug("discoverLocks()");

    def uri = global_apiURL + '/users/locks/mine'

    def headers = [
        "Accept-Version":global_HeaderAcceptVersion,
        "x-august-api-key":global_HeaderApiKey,
        "x-kease-api-key":global_HeaderApiKey,
        "Content-Type":"application/json",
        "User-Agent":global_HeaderUserAgent,
        "x-august-access-token":state.access_token
    ]

    def params = [ uri: uri, headers:headers]
    LogDebug("discoverLocks-params ${params}")

    def reJson = ''
    try
    {
        httpGet(params) { response ->
            def reCode = response.getStatus();
            reJson = response.getData();
            LogDebug("reCode: ${reCode}")
            LogDebug("reJson: ${reJson}")
        }
    }
    catch (groovyx.net.http.HttpResponseException e)
    {
        LogError("discoverLocks failed -- ${e.getLocalizedMessage()}: ${e.response.data}")
        return false;
    }

    reJson.each
    {
        LogDebug("LockID: ${it.key}")
        LogDebug("LockName: ${it.value['LockName']}")
        LogDebug("macAddress: ${it.value['macAddress']}")
        LogDebug("HouseID: ${it.value['HouseID']}")
        LogDebug("HouseName: ${it.value['HouseName']}")

        lockStatus = getLock(it.key)
        LogDebug("LockStatus: ${lockStatus.LockStatus.doorState}")

        // NOTE: the namespace below ('thecloudtaylor') must match the namespace of the
        // installed lock DRIVERS. If you fork and re-namespace the drivers too, update
        // these two strings to match your driver namespace.
        try
        {
            if (lockStatus.doorState != "init")
            {
                addChildDevice(
                    'thecloudtaylor',
                    'August Lock with DoorSense',
                    "${it.key}",
                    [
                        name: "August Lock with DoorSense",
                        label: "${it.value['HouseName']} - ${it.value['LockName']}"
                    ])
            }
            else
            {
                addChildDevice(
                    'thecloudtaylor',
                    'August Lock',
                    "${it.key}",
                    [
                        name: "August Lock",
                        label: "${it.value['HouseName']} - ${it.value['LockName']}"
                    ])
            }
        }
        catch (com.hubitat.app.exception.UnknownDeviceTypeException e)
        {
            LogError("${e.message} - you need to install the appropriate driver.")
        }
        catch (IllegalArgumentException ignored)
        {
            //Intentionally ignored. Expected if device id already exists in HE.
        }
    }
}

def refreshLocks()
{
    LogDebug("refreshLocks()");

    def children = getChildDevices()
    children.each
    {
        if (it != null)
        {
            updateLockDeviceStatus(it);
        }
    }

    if (refreshIntervals != "0" && refreshIntervals != null)
    {
        LogInfo("Updated Locks, Next Update in ${refreshIntervals} min.")
    }
    else
    {
        LogInfo("Auto Refresh Disabled.")
    }
}

def getLock(deviceID)
{
    LogDebug("getLock(deviceID=${deviceID})");

    def uri = global_apiURL + "/locks/${deviceID}"

    def headers = [
        "Accept-Version":global_HeaderAcceptVersion,
        "x-august-api-key":global_HeaderApiKey,
        "x-kease-api-key":global_HeaderApiKey,
        "Content-Type":"application/json",
        "User-Agent":global_HeaderUserAgent,
        "x-august-access-token":state.access_token
    ]

    def params = [ uri: uri, headers:headers]
    LogDebug("getLock-params ${params}")

    def reJson = ''
    try
    {
        httpGet(params) { response ->
            def reCode = response.getStatus();
            reJson = response.getData();
            LogDebug("reCode: ${reCode}")
            LogDebug("reJson: ${reJson}")
        }
    }
    catch (groovyx.net.http.HttpResponseException e)
    {
        LogError("getLock failed -- ${e.getLocalizedMessage()}: ${e.response.data}")
        return false;
    }

    return reJson;
}

def updateLockDeviceStatus(com.hubitat.app.DeviceWrapper device)
{
    LogDebug("updateLockDeviceStatus()");

    def deviceID = device.getDeviceNetworkId();
    def reJson = getLock(deviceID)

    def lockStatus = reJson.LockStatus.status
    LogDebug("updateLockDeviceStatus-status: ${lockStatus}")
    sendEvent(device, [name: 'lock', value: lockStatus])

    def doorState = reJson.LockStatus.doorState
    LogDebug("updateLockDeviceStatus-doorState: ${doorState}")
    if (doorState != "init")
    {
        sendEvent(device, [name: 'contact', value: doorState])
    }

    def batteryLevel = reJson.battery
    LogDebug("updateLockDeviceStatus-battery: ${batteryLevel}")
    if (batteryLevel > 0)
    {
        sendEvent(device, [name: 'battery', value: (batteryLevel*100).intValue()])
    }

    if (reJson.containsKey("keypad"))
    {
        LogDebug("Keypad Found with ID: ${reJson.keypad._id}")
        device.updateKeypad(reJson.keypad)
    }
}

def discoverKeypad(com.hubitat.app.DeviceWrapper device)
{
    LogDebug("discoverKeypad()");

    def deviceID = device.getDeviceNetworkId();
    def reJson = getLock(deviceID)

    if (reJson.containsKey("keypad"))
    {
        LogInfo("Keypad Found")
        device.createChildKeypad(reJson.keypad._id, reJson.keypad.lockID)
    }
    updateLockDeviceStatus(device)
}

def lockDoor(com.hubitat.app.DeviceWrapper device)
{
    LogDebug("lockDoor()");

    def deviceID = device.getDeviceNetworkId();
    def uri = global_apiURL + "/remoteoperate/${deviceID}/lock"

    def headers = [
        "Accept-Version":global_HeaderAcceptVersion,
        "x-august-api-key":global_HeaderApiKey,
        "x-kease-api-key":global_HeaderApiKey,
        "Content-Type":"application/json",
        "User-Agent":global_HeaderUserAgent,
        "x-august-access-token":state.access_token
    ]

    def params = [ uri: uri, headers:headers]
    LogDebug("lockDoor-params ${params}")

    try
    {
        httpPut(params) { response ->
            def reCode = response.getStatus();
            def reJson = response.getData();
            LogDebug("reCode: ${reCode}")
            LogDebug("reJson: ${reJson}")
        }
    }
    catch (groovyx.net.http.HttpResponseException e)
    {
        LogError("lockDoor failed -- ${e.getLocalizedMessage()}: ${e.response.data}")
        return false;
    }
    updateLockDeviceStatus(device)
    LogInfo("Door Lock Request Completed")
}

def unlockDoor(com.hubitat.app.DeviceWrapper device)
{
    LogDebug("unlockDoor()");

    def deviceID = device.getDeviceNetworkId();
    def uri = global_apiURL + "/remoteoperate/${deviceID}/unlock"

    def headers = [
        "Accept-Version":global_HeaderAcceptVersion,
        "x-august-api-key":global_HeaderApiKey,
        "x-kease-api-key":global_HeaderApiKey,
        "Content-Type":"application/json",
        "User-Agent":global_HeaderUserAgent,
        "x-august-access-token":state.access_token
    ]

    def params = [ uri: uri, headers:headers]
    LogDebug("unlockDoor-params ${params}")

    try
    {
        httpPut(params) { response ->
            def reCode = response.getStatus();
            def reJson = response.getData();
            LogDebug("reCode: ${reCode}")
            LogDebug("reJson: ${reJson}")
        }
    }
    catch (groovyx.net.http.HttpResponseException e)
    {
        LogError("unlockDoor failed -- ${e.getLocalizedMessage()}: ${e.response.data}")
        return false;
    }
    updateLockDeviceStatus(device)
    LogInfo("Door Unlock Request Completed")
}

def getLockCodes(com.hubitat.app.DeviceWrapper lockDevice, com.hubitat.app.DeviceWrapper keypadDevice)
{
    def lockDeviceID = lockDevice.getDeviceNetworkId();

    LogDebug("getLockCodes(deviceID=${lockDeviceID})");

    def uri = global_apiURL + "/locks/${lockDeviceID}/pins"

    def headers = [
        "Accept-Version":global_HeaderAcceptVersion,
        "x-august-api-key":global_HeaderApiKey,
        "x-kease-api-key":global_HeaderApiKey,
        "Content-Type":"application/json",
        "User-Agent":global_HeaderUserAgent,
        "x-august-access-token":state.access_token
    ]

    def params = [ uri: uri, headers:headers]
    LogDebug("getLockCodes-params ${params}")

    def reJson = ''
    try
    {
        httpGet(params) { response ->
            def reCode = response.getStatus();
            reJson = response.getData();
            LogDebug("reCode: ${reCode}")
            LogDebug("reJson: ${reJson}")
        }
    }
    catch (groovyx.net.http.HttpResponseException e)
    {
        LogError("getLockCodes failed -- ${e.getLocalizedMessage()}: ${e.response.data}")
        return false;
    }

    def lockCodesJson = '{'
    reJson.loaded.each { code ->
        if (lockCodesJson.endsWith('}'))
        {
            lockCodesJson += ','
        }
        lockCodesJson += ('"' + code.slot + '":{"name":"' + code.firstName + ' ' + code.lastName + '","code":"' + code.pin + '"}')
    }
    lockCodesJson += '}'

    // Pins are in clear text so not logged.
    sendEvent(keypadDevice, [name: 'lockCodes', value: encrypt(lockCodesJson)])
}

def deleteCode(com.hubitat.app.DeviceWrapper lockDevice, com.hubitat.app.DeviceWrapper keypadDevice, Map params)
{
    def codePosition = params.codeposition;
    def lockDeviceID = lockDevice.getDeviceNetworkId();

    LogDebug("deleteCode() deviceID=${lockDeviceID}; codePosition=${codePosition}")
    LogError("deleteCode Not Yet Supported")
    // The August API is undocumented and this was never implemented upstream.
    // See the unexplored list at https://medium.com/@nolanbrown/august-lock-rest-apis-the-basics-7ec7f31e7874
}

def setCode(com.hubitat.app.DeviceWrapper lockDevice, com.hubitat.app.DeviceWrapper keypadDevice, Map params)
{
    def pincode = params.pincode;
    def codePosition = params.codeposition;
    def name = params.name
    def lockDeviceID = lockDevice.getDeviceNetworkId();

    LogDebug("setCode() deviceID=${lockDeviceID}; codePosition=${codePosition}; name=${name}")
    LogError("setCode Not Yet Supported")
    // The August API is undocumented and this was never implemented upstream.
    // Likely PUT /locks/adduser/{lockID}/{otherUserId}/{type} then PUT /locks/{lockID}/users/{userID}/pin
}

def grandChildDeviceHandler(com.hubitat.app.DeviceWrapper lockDevice, com.hubitat.app.DeviceWrapper keypadDevice, method, Map params=null)
{
    LogDebug("grandChildDeviceHandler(method=${method})");

    switch (method){
        case 'getLockCodes':
            getLockCodes(lockDevice, keypadDevice)
        break
        case 'deleteCode':
            deleteCode(lockDevice, keypadDevice, params)
        break
        case 'setCode':
            setCode(lockDevice, keypadDevice, params)
        break
        default:
            LogError("No method named: ${method}")
    }
}

def getDiscoverButton()
{
    if (state.access_token == null)
    {
        section
        {
            paragraph "Device discovery button is hidden until authorization is completed."
        }
    }
    else
    {
        section
        {
            input 'discoverDevices', 'button', title: 'Discover', submitOnChange: true
        }
    }
}

def getLoginLink() {
    section{
        href(
            name       : 'loginHref',
            title      : 'Login Options',
            page       : 'loginPage',
            description: 'Access Login Options'
        )
    }
}

def getDebugLink() {
    section{
        href(
            name       : 'debugHref',
            title      : 'Debug buttons',
            page       : 'debugPage',
            description: 'Access debug buttons (force Token refresh, delete child devices, refresh devices)'
        )
    }
}

def listDiscoveredDevices() {
    def children = getChildDevices()
    def builder = new StringBuilder()
    builder << "<ul>"
    children.each {
        if (it != null) {
            builder << "<li><a href='/device/edit/${it.getId()}'>${it.getLabel()}</a></li>"
        }
    }
    builder << "</ul>"
    def links = builder.toString()
    section {
        paragraph "Discovered devices are listed below:"
        paragraph links
    }
    section {
        paragraph "Refresh interval (how often devices are automatically refreshed/polled):"
        input name: "refreshIntervals", type: "enum", title: "Set the refresh interval.", options: [0:"off", 1:"1 minute", 2:"2 minutes", 5:"5 minutes",10:"10 minutes",15:"15 minutes",30:"30 minutes",55:"55 minutes"], required: true, defaultValue: "5", submitOnChange: true
    }
}


def appButtonHandler(btn) {
    switch (btn) {
    case 'login':
        sessionRequest(settings.loginMethod, settings.username, settings.password)
        sendVerificationCodeRequest(settings.loginMethod, settings.username)
        break
    case 'verify':
        sendVerificationCodeResponse(settings.loginMethod, settings.username, settings.twoFAcode)
        break
    case 'discoverDevices':
        discoverDevices()
        break
    case 'refreshToken':
        refreshToken()
        break
    case 'deleteDevices':
        deleteDevices()
        break
    case 'refreshLocks':
        refreshLocks()
        break
    case 'initialize':
        initialize()
        break
    }
}

def deleteDevices()
{
    def children = getChildDevices()
    LogInfo("Deleting all child devices: ${children}")
    children.each {
        if (it != null) {
            deleteChildDevice(it.getDeviceNetworkId())
        }
    }
}

def discoverDevices()
{
    LogDebug("discoverDevices()");

    discoverLocks()

    def children = getChildDevices()
    LogDebug("All child devices: ${children}")
    children.each {
        discoverKeypad(it)
    }
    refreshLocks()
}
