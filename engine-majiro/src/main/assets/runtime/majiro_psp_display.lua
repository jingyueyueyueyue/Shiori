-- Only explicit movie presentation ownership; no display clock or present ABI.
local M={hashes={owner=1392810308}}
function M.install(define,state,options)
  define(M.hashes.owner,function(vm,args)
    assert(#args==1 and(args[1]==0 or args[1]==1),'movie owner signature')
    if not options.psp_movie_owner then vm:fail('movie ownership provider unavailable')end
    if options.psp_movie_owner(args[1])~=0 then vm:fail('movie ownership rejected')end
    state.psp_display_owner=args[1]==1
    return 0
  end)
end
return M
