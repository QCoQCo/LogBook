import js from '@eslint/js'
import globals from 'globals'
import reactHooks from 'eslint-plugin-react-hooks'
import react from 'eslint-plugin-react'
import reactRefresh from 'eslint-plugin-react-refresh'
import { defineConfig, globalIgnores } from 'eslint/config'

export default defineConfig([
	globalIgnores(['dist']),
	{
		files: ['**/*.{js,jsx}'],
		extends: [
			js.configs.recommended,
			react.configs.flat.recommended,
			react.configs.flat['jsx-runtime'],
			reactHooks.configs['recommended-latest'],
			reactRefresh.configs.vite,
		],
		languageOptions: {
			ecmaVersion: 2020,
			globals: globals.browser,
			parserOptions: {
				ecmaVersion: 'latest',
				ecmaFeatures: { jsx: true },
				sourceType: 'module',
			},
		},
		settings: { react: { version: '19' } },
		rules: {
			'react/prop-types': 'off',
			// 동작에 영향이 없는 기존 항목은 경고로 두고, 정의되지 않은 변수나 훅 규칙 위반 같은 오류만 CI를 막는다
			'no-unused-vars': ['warn', { varsIgnorePattern: '^[A-Z_]' }],
			'no-empty': 'warn',
			'no-useless-escape': 'warn',
			'react/display-name': 'warn',
			'react/no-unknown-property': 'warn',
			'react-refresh/only-export-components': 'warn',
		},
	},
])
