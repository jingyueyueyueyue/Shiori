-- Real local RTC capture only. Resettable timers are implemented in game MJO.
local M={hashes={rtc_capture=2868306825,rtc_field=2360306665}}
function M.install(define,state,options)
  local rtc
  local function integer(value,minimum)
    return type(value)=='number'and value%1==0 and value>=(minimum or -2147483648)and value<=2147483647
  end
  define(M.hashes.rtc_capture,function(vm,args)
    assert(#args==0,'PSP local clock capture signature')
    if not options.psp_rtc then vm:fail('PSP local clock provider unavailable')end
    local value=options.psp_rtc()
    if type(value)~='table'then vm:fail('PSP local clock snapshot missing')end
    local values={value.year,value.month,value.day,value.hour,value.minute,value.second,value.microsecond}
    local limits={{1,65535},{1,12},{1,31},{0,23},{0,59},{0,60},{0,999999}}
    for n=1,7 do
      if not integer(values[n],limits[n][1])or values[n]>limits[n][2]then vm:fail('invalid PSP local clock field')end
    end
    rtc=values
    return 0
  end)
  define(M.hashes.rtc_field,function(vm,args)
    assert(#args==1 and integer(args[1],0)and args[1]<=6,'PSP local clock field signature')
    if not rtc then vm:fail('PSP local clock has not been captured')end
    return rtc[args[1]+1]
  end)
end
return M
