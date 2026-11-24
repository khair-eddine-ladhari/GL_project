'use client'

import { createContext, useContext } from 'react'

// Actions a dashboard layout shares with its pages (e.g. opening the shared modal).
export const PageContext = createContext({})
export const usePageContext = () => useContext(PageContext)
