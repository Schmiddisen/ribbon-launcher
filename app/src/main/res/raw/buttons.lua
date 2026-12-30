-- Written by Ribbon (https://github.com/Schmiddisen/ribbon-launcher).
-- Holding a page button opens Ribbon's light panel or home screen; a short press still turns the page.
-- The screen also turns with the reader, and the page buttons change places with it.
-- Change or turn this off in Ribbon's settings. Edits made here are overwritten.

-- Android key code -> what holding that key opens
local actions = {
    -- KEYS
}

local opposite = { [21] = 22, [22] = 21, [92] = 93, [93] = 92 }

local Device = require("device")
local Input = Device.input
local UIManager = require("ui/uimanager")

local HOLD = 0.5 -- seconds
local GAP = 0.7 -- longer than the pause before a held key starts to repeat

local turn_screen = TURN_SCREEN
-- Whether Android itself swaps the key codes when the screen is upside down
local android_swaps = ANDROID_SWAPS
if android_swaps then Input:disableRotationMap() end -- or KOReader would swap them back

if turn_screen then
    local ok, android = pcall(require, "android")
    local SENSOR_LANDSCAPE, SENSOR_PORTRAIT = 6, 7 -- android.content.pm.ActivityInfo
    if ok and android.hasNativeRotation() then
        local Screen = Device.screen
        function Screen:setRotationMode(mode)
            android.orientation.set(mode % 2 == 0 and SENSOR_PORTRAIT or SENSOR_LANDSCAPE)
        end
        Screen:setRotationMode(Screen:getRotationMode())
    end
end

local function action(code)
    if not android_swaps and Device.screen:getRotationMode() == 2 then code = opposite[code] end
    return actions[code]
end

local original = Input.handleKeyBoardEv
local waiting -- key that is down and may still become a hold
local fired -- key whose hold has run
local last = 0 -- when that key was last reported down

local function open()
    fired, waiting = waiting, nil
    Device:openLink(action(fired))
end

-- After a slow page the release may still be in the queue; let it be read before deciding.
local function hold()
    UIManager:scheduleIn(0.05, open)
end

local function forget()
    UIManager:unschedule(hold)
    UIManager:unschedule(open)
end

function Input:handleKeyBoardEv(ev)
    if not action(ev.code) then return original(self, ev) end
    if ev.value ~= 0 then
        local now = ev.time.sec + ev.time.usec / 1000000
        -- Ribbon usually gets the release of a hold, so only a pause tells a new press from a repeat.
        local repeated = waiting == ev.code or fired == ev.code and now - last < GAP
        last = now
        if not repeated then
            forget()
            waiting, fired = ev.code, nil
            UIManager:scheduleIn(HOLD, hold)
        end
        return
    end
    if waiting ~= ev.code then
        fired = nil
        return
    end
    forget()
    waiting = nil
    local press = original(self, { type = ev.type, code = ev.code, value = 1, time = ev.time })
    UIManager:nextTick(function()
        local release = original(self, ev)
        if release then UIManager:handleInputEvent(release) end
    end)
    return press
end
